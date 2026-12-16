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
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.joda.time.DateTime;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;

/**
 * Keeps the time of the last OCPP message and of the last WebSocket pong of each station in memory, and saves
 * them to the database periodically and on shutdown. This way, the database load does not depend on how often
 * stations send messages or answer pings.
 *
 * <p>The saved timestamps can therefore lag by up to {@code steve.ocpp.activity-save-interval}, or lose that
 * much on a crash. Only what is not saved yet is kept in memory: a station's entry is removed once it is saved,
 * unless it changed in the meantime.
 *
 * @see <a href="https://github.com/steve-community/steve/issues/2164">Issue 2164</a>
 */
@Slf4j
@Service
public class ChargePointActivityServiceDefault implements ChargePointActivityService {

    private final OcppServerRepository ocppServerRepository;
    private final TaskScheduler taskScheduler;
    private final Duration saveInterval;

    private final Map<String, ChargeBoxActivity> unsavedActivity = new ConcurrentHashMap<>();

    private ScheduledFuture<?> scheduledSaving;

    public ChargePointActivityServiceDefault(OcppServerRepository ocppServerRepository,
                                             TaskScheduler taskScheduler,
                                             SteveProperties steveProperties) {
        this.ocppServerRepository = ocppServerRepository;
        this.taskScheduler = taskScheduler;
        this.saveInterval = steveProperties.getOcpp().getActivitySaveInterval();
    }

    @PostConstruct
    void startSaving() {
        scheduledSaving = taskScheduler.scheduleWithFixedDelay(
            this::saveAll,
            Instant.now().plus(saveInterval),
            saveInterval
        );
    }

    @PreDestroy
    void stopSaving() {
        scheduledSaving.cancel(false);
        saveAll();
    }

    @Override
    public void ocppMessageReceived(String chargeBoxId) {
        update(chargeBoxId, new ChargeBoxActivity(DateTime.now(), null));
    }

    @Override
    public void pongReceived(String chargeBoxId) {
        update(chargeBoxId, new ChargeBoxActivity(null, DateTime.now()));
    }

    /**
     * The activity of the given stations: the unsaved timestamps in memory, completed with the saved ones.
     * An entry is removed from memory only after it is saved, so a timestamp is always in one or the other.
     */
    @Override
    public Map<String, ChargeBoxActivity> getLatestActivity(Collection<String> chargeBoxIds) {
        if (chargeBoxIds.isEmpty()) {
            return Map.of();
        }

        var saved = ocppServerRepository.getChargeboxActivity(chargeBoxIds);
        Map<String, ChargeBoxActivity> latest = new HashMap<>();
        for (var chargeBoxId : chargeBoxIds) {
            var inMemory = unsavedActivity.getOrDefault(chargeBoxId, ChargeBoxActivity.NONE);
            latest.put(chargeBoxId, inMemory.withDefaultsFrom(saved.get(chargeBoxId)));
        }
        return latest;
    }

    // synchronized, so that stopSaving() waits for a periodic save that is still running
    synchronized void saveAll() {
        var toSave = Map.copyOf(unsavedActivity);
        if (toSave.isEmpty()) {
            return;
        }

        try {
            ocppServerRepository.updateChargeboxActivity(toSave);
        } catch (Exception e) {
            log.error("Failed to save the activity of {} station(s), kept for the next attempt", toSave.size(), e);
            return;
        }

        // Removes an entry only if it did not change during the save. Otherwise, the newer value is saved next time.
        toSave.forEach(unsavedActivity::remove);
    }

    /**
     * Stores what was just received, keeping the other unsaved timestamp of the station, if any.
     */
    private void update(String chargeBoxId, ChargeBoxActivity received) {
        unsavedActivity.merge(chargeBoxId, received, (unsaved, _) -> received.withDefaultsFrom(unsaved));
    }
}
