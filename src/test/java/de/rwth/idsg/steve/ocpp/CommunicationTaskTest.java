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
package de.rwth.idsg.steve.ocpp;

import de.rwth.idsg.steve.ocpp.task.ClearCacheTask;
import de.rwth.idsg.steve.repository.dto.ChargePointSelect;
import de.rwth.idsg.steve.web.dto.ocpp.MultipleChargePointSelect;
import ocpp.cp._2015._10.ClearCacheStatus;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

public class CommunicationTaskTest {

    @Test
    public void assignsUniqueUuidsDuringConstruction() {
        var first = new ClearCacheTask(new MultipleChargePointSelect());
        var second = new ClearCacheTask(new MultipleChargePointSelect());

        assertNotNull(first.getTaskUuid());
        assertNotNull(second.getTaskUuid());
        assertNotEquals(first.getTaskUuid(), second.getTaskUuid());
    }

    @Test
    public void finishesWhenAllStationsHaveResponseOrError() {
        var task = createTask("A", "B");

        task.failed("A", new RuntimeException("no connection"));
        assertFalse(task.isFinished());
        assertEquals(Set.of("A"), task.getCompletedStations());

        task.success("B", ClearCacheStatus.ACCEPTED);
        assertTrue(task.isFinished());
        assertEquals(Set.of("A", "B"), task.getCompletedStations());
    }

    @Test
    public void ignoresFurtherResultsOfSameStation() {
        OcppCallback<ClearCacheStatus> callback = mock();
        var task = createTask("A", "B");
        task.addCallback(callback);
        var first = new RuntimeException("first");

        task.failed("A", first);
        task.failed("A", new RuntimeException("second"));
        task.success("A", ClearCacheStatus.ACCEPTED);

        assertFalse(task.isFinished());
        assertEquals("first", task.getResultMap().get("A").getErrorMessage());
        assertNull(task.getResultMap().get("A").getResponse());
        verify(callback).failed(task, "A", first);
        verifyNoMoreInteractions(callback);
    }

    @Test
    public void finishesEvenIfCallbackFails() {
        OcppCallback<ClearCacheStatus> callback = mock();
        doThrow(new RuntimeException("callback problem")).when(callback).success(any(), any(), any(ClearCacheStatus.class));
        var task = createTask("A");
        task.addCallback(callback);

        // the default callback fails because of the missing status
        task.success("A", (ClearCacheStatus) null);
        assertTrue(task.isFinished());

        task = createTask("A");
        task.addCallback(callback);
        task.success("A", ClearCacheStatus.ACCEPTED);
        assertTrue(task.isFinished());
        assertEquals("Accepted", task.getResultMap().get("A").getResponse());
    }

    @Test
    public void doesNotFinishWhileCallbackOfAnotherStationIsRunning() throws Exception {
        var callbackStarted = new CountDownLatch(1);
        var releaseCallback = new CountDownLatch(1);
        OcppCallback<ClearCacheStatus> callback = mock();
        var task = createTask("A", "B");
        task.addCallback(callback);
        doAnswer(invocation -> {
            callbackStarted.countDown();
            return releaseCallback.await(10, TimeUnit.SECONDS);
        }).when(callback).success(task, "A", ClearCacheStatus.ACCEPTED);

        var firstResult = CompletableFuture.runAsync(() -> task.success("A", ClearCacheStatus.ACCEPTED));
        CompletableFuture<Void> secondResult;
        try {
            assertTrue(callbackStarted.await(10, TimeUnit.SECONDS));

            task.success("B", ClearCacheStatus.ACCEPTED);
            assertFalse(task.isFinished());
            assertEquals(Set.of("B"), task.getCompletedStations());

            secondResult = CompletableFuture.runAsync(() -> task.failed("A", new RuntimeException("second")));
        } finally {
            releaseCallback.countDown();
        }

        CompletableFuture.allOf(firstResult, secondResult).get(10, TimeUnit.SECONDS);
        assertTrue(task.isFinished());
        assertNull(task.getResultMap().get("A").getErrorMessage());
        assertEquals(Set.of("A", "B"), task.getCompletedStations());
    }

    private static ClearCacheTask createTask(String... chargeBoxIds) {
        var params = new MultipleChargePointSelect();
        params.setChargePointSelectList(
            List.of(chargeBoxIds).stream().map(id -> new ChargePointSelect(OcppProtocol.V_16_JSON, id)).toList()
        );
        return new ClearCacheTask(params);
    }
}
