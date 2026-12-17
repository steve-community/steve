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
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.joda.time.DateTime;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;

/**
 * Keeps the last heartbeat of each station in memory, and saves them to the database periodically and on shutdown.
 * This way, the database load does not depend on how often stations send messages.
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

    private final Map<String, DateTime> unsavedActivity = new ConcurrentHashMap<>();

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
        unsavedActivity.put(chargeBoxId, DateTime.now());
    }

    /**
     * The unsaved timestamps in memory, or else the saved ones. The database is queried only for the stations
     * that are not in memory.
     *
     * <p>Memory is read first, on purpose. An entry is removed from memory only after it is saved, so a station
     * that is not in memory has its latest timestamp in the database already. Reading the database first could
     * miss a periodic save that lands between the two reads, and return the value from before that save.
     */
    @Override
    public Map<String, DateTime> getLatestActivity(Collection<String> chargeBoxIds) {
        Map<String, DateTime> latest = new HashMap<>();
        List<String> notInMemory = new ArrayList<>();
        for (var chargeBoxId : chargeBoxIds) {
            var unsaved = unsavedActivity.get(chargeBoxId);
            if (unsaved == null) {
                notInMemory.add(chargeBoxId);
            } else {
                latest.put(chargeBoxId, unsaved);
            }
        }

        if (!notInMemory.isEmpty()) {
            latest.putAll(ocppServerRepository.getChargeboxActivity(notInMemory));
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
}
