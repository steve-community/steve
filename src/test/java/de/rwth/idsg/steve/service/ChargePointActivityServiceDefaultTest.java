/*
 * SteVe - SteckdosenVerwaltung - https://github.com/steve-community/steve
 * Copyright (C) 2013-2026 SteVe Community Team
 * All Rights Reserved.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package de.rwth.idsg.steve.service;

import de.rwth.idsg.steve.config.SteveProperties;
import de.rwth.idsg.steve.repository.OcppServerRepository;
import de.rwth.idsg.steve.repository.dto.ChargeBoxActivity;
import org.joda.time.DateTime;
import org.joda.time.DateTimeUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.scheduling.TaskScheduler;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledFuture;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class ChargePointActivityServiceDefaultTest {

    private static final DateTime FIRST = new DateTime(2026, 1, 1, 0, 0);
    private static final DateTime SECOND = FIRST.plusMinutes(1);
    private static final DateTime THIRD = SECOND.plusMinutes(1);

    private OcppServerRepository repository;
    private ChargePointActivityServiceDefault service;

    @BeforeEach
    public void setup() {
        repository = mock(OcppServerRepository.class);
        service = new ChargePointActivityServiceDefault(repository, mock(TaskScheduler.class), new SteveProperties());
        DateTimeUtils.setCurrentMillisFixed(FIRST.getMillis());
    }

    @AfterEach
    public void resetClock() {
        DateTimeUtils.setCurrentMillisSystem();
    }

    @Test
    public void keepsEachTimestampInMemoryWithoutSaving() {
        service.ocppMessageReceived("cb1");
        Assertions.assertEquals(new ChargeBoxActivity(FIRST, null), inMemory("cb1"));

        DateTimeUtils.setCurrentMillisFixed(SECOND.getMillis());
        service.pongReceived("cb1");
        Assertions.assertEquals(new ChargeBoxActivity(FIRST, SECOND), inMemory("cb1"));

        DateTimeUtils.setCurrentMillisFixed(THIRD.getMillis());
        service.ocppMessageReceived("cb1");
        Assertions.assertEquals(new ChargeBoxActivity(THIRD, SECOND), inMemory("cb1"));

        verify(repository, never()).updateChargeboxActivity(any());
    }

    @Test
    public void saveAllSavesOnlyWhatChangedSinceTheLastSave() {
        service.ocppMessageReceived("cb1");
        service.ocppMessageReceived("cb2");

        service.saveAll();
        Assertions.assertEquals(
            Map.of("cb1", new ChargeBoxActivity(FIRST, null), "cb2", new ChargeBoxActivity(FIRST, null)),
            lastSaved()
        );

        DateTimeUtils.setCurrentMillisFixed(SECOND.getMillis());
        service.ocppMessageReceived("cb2");
        service.saveAll();
        Assertions.assertEquals(Map.of("cb2", new ChargeBoxActivity(SECOND, null)), lastSaved());

        service.saveAll();
        verify(repository, times(2)).updateChargeboxActivity(any());
    }

    @Test
    public void saveAllRemovesWhatItSaved() {
        service.ocppMessageReceived("cb1");

        service.saveAll();

        Assertions.assertEquals(ChargeBoxActivity.NONE, inMemory("cb1"));
    }

    @Test
    public void saveAllKeepsWhatChangedDuringTheSave() {
        service.ocppMessageReceived("cb1");

        doAnswer(_ -> {
            DateTimeUtils.setCurrentMillisFixed(SECOND.getMillis());
            service.pongReceived("cb1");
            return null;
        }).when(repository).updateChargeboxActivity(any());
        service.saveAll();

        Assertions.assertEquals(new ChargeBoxActivity(FIRST, SECOND), inMemory("cb1"));

        reset(repository);
        service.saveAll();
        Assertions.assertEquals(Map.of("cb1", new ChargeBoxActivity(FIRST, SECOND)), lastSaved());
        Assertions.assertEquals(ChargeBoxActivity.NONE, inMemory("cb1"));
    }

    @Test
    public void failedSaveIsRetriedWithTheNextSave() {
        service.ocppMessageReceived("cb1");
        doThrow(new RuntimeException("database down")).when(repository).updateChargeboxActivity(any());
        service.saveAll();

        Assertions.assertEquals(new ChargeBoxActivity(FIRST, null), inMemory("cb1"));

        reset(repository);
        service.saveAll();

        Assertions.assertEquals(Map.of("cb1", new ChargeBoxActivity(FIRST, null)), lastSaved());
    }

    @Test
    public void latestActivityOfNoStationsDoesNotQueryTheDatabase() {
        Assertions.assertEquals(Map.of(), service.getLatestActivity(List.of()));
        verifyNoInteractions(repository);
    }

    @Test
    public void latestActivityTakesFromTheDatabaseWhatIsNotInMemory() {
        when(repository.getChargeboxActivity(List.of("cb1", "cb2", "cb3"))).thenReturn(Map.of(
            "cb1", new ChargeBoxActivity(FIRST, FIRST),
            "cb2", new ChargeBoxActivity(FIRST, null)
        ));
        DateTimeUtils.setCurrentMillisFixed(SECOND.getMillis());
        service.pongReceived("cb1");
        service.ocppMessageReceived("cb3");

        var latest = service.getLatestActivity(List.of("cb1", "cb2", "cb3"));

        Assertions.assertEquals(new ChargeBoxActivity(FIRST, SECOND), latest.get("cb1"));
        Assertions.assertEquals(new ChargeBoxActivity(FIRST, null), latest.get("cb2"));
        Assertions.assertEquals(new ChargeBoxActivity(SECOND, null), latest.get("cb3"));
    }

    @Test
    public void savesEveryIntervalStartingOneIntervalFromNow() {
        var taskScheduler = mock(TaskScheduler.class);
        var interval = new SteveProperties().getOcpp().getActivitySaveInterval();
        service = new ChargePointActivityServiceDefault(repository, taskScheduler, new SteveProperties());
        ArgumentCaptor<Runnable> task = ArgumentCaptor.forClass(Runnable.class);
        ArgumentCaptor<Instant> startTime = ArgumentCaptor.forClass(Instant.class);

        var before = Instant.now();
        service.startSaving();
        var after = Instant.now();

        verify(taskScheduler).scheduleWithFixedDelay(task.capture(), startTime.capture(), eq(interval));
        Assertions.assertFalse(startTime.getValue().isBefore(before.plus(interval)));
        Assertions.assertFalse(startTime.getValue().isAfter(after.plus(interval)));

        service.ocppMessageReceived("cb1");
        task.getValue().run();
        Assertions.assertEquals(Map.of("cb1", new ChargeBoxActivity(FIRST, null)), lastSaved());
    }

    @Test
    public void stopSavingCancelsTheScheduleAndSavesWhatIsLeft() {
        var taskScheduler = mock(TaskScheduler.class);
        ScheduledFuture<?> scheduledSaving = mock(ScheduledFuture.class);
        when(taskScheduler.scheduleWithFixedDelay(any(Runnable.class), any(Instant.class), any(Duration.class)))
            .thenAnswer(_ -> scheduledSaving);
        service = new ChargePointActivityServiceDefault(repository, taskScheduler, new SteveProperties());

        service.startSaving();
        service.ocppMessageReceived("cb1");
        service.stopSaving();

        verify(scheduledSaving).cancel(false);
        Assertions.assertEquals(Map.of("cb1", new ChargeBoxActivity(FIRST, null)), lastSaved());
    }

    /**
     * What is in memory for the station, as the repository mock has nothing saved.
     */
    private ChargeBoxActivity inMemory(String chargeBoxId) {
        return service.getLatestActivity(List.of(chargeBoxId)).get(chargeBoxId);
    }

    @SuppressWarnings("unchecked")
    private Map<String, ChargeBoxActivity> lastSaved() {
        ArgumentCaptor<Map<String, ChargeBoxActivity>> captor = ArgumentCaptor.forClass(Map.class);
        verify(repository, atLeastOnce()).updateChargeboxActivity(captor.capture());
        return captor.getValue();
    }
}
