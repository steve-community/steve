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
package de.rwth.idsg.steve.ocpp.ws;

import de.rwth.idsg.steve.ocpp.ws.custom.WsSessionSelectStrategyEnum;
import org.joda.time.DateTime;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.support.NoOpTaskScheduler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.adapter.jetty.JettyWebSocketSession;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class SessionContextStoreTest {

    private static final Duration PING_INTERVAL = Duration.ofMinutes(15);

    @Test
    public void testAdd() {
        var store = new SessionContextStoreImpl(
            WsSessionSelectStrategyEnum.ALWAYS_LAST,
            PING_INTERVAL,
            new NoOpTaskScheduler(),
            new FutureResponseContextStoreImpl()
        );

        int sizeBeforeAdd = store.getSize("foo");
        Assertions.assertEquals(0, sizeBeforeAdd);

        // add first
        {
            store.add("foo", getMockSession());
            int sizeAfterAdd =  store.getSize("foo");
            Assertions.assertEquals(1, sizeAfterAdd);
        }

        // add second
        {
            store.add("foo", getMockSession());
            int sizeAfterAdd =  store.getSize("foo");
            Assertions.assertEquals(2, sizeAfterAdd);
        }
    }

    @Test
    public void testRemove() {
        var store = new SessionContextStoreImpl(
            WsSessionSelectStrategyEnum.ALWAYS_LAST,
            PING_INTERVAL,
            new NoOpTaskScheduler(),
            new FutureResponseContextStoreImpl()
        );

        int sizeBeforeAdd = store.getSize("foo");
        Assertions.assertEquals(0, sizeBeforeAdd);

        var session1 = getMockSession();
        var session2 = getMockSession();

        // prepare with 2 sessions
        {
            store.add("foo", session1);
            store.add("foo", session2);
            int sizeAfterAdd = store.getSize("foo");

            Assertions.assertEquals(2, sizeAfterAdd);
            Assertions.assertEquals(2, store.getSize("foo"));
        }

        // remove first
        {
            store.remove("foo", session1);
            int sizeAfterRemove = store.getSize("foo");
            Assertions.assertEquals(1, sizeAfterRemove);
        }

        // remove second
        {
            store.remove("foo", session2);
            int sizeAfterRemove = store.getSize("foo");
            Assertions.assertEquals(0, sizeAfterRemove);
        }

        // try removing another non-existing
        {
            store.remove("foo", getMockSession());
            int sizeAfterRemove = store.getSize("foo");
            Assertions.assertEquals(0, sizeAfterRemove);
            Assertions.assertEquals(0, store.getSize("foo"));
        }
    }

    @Test
    public void testCloseSession() throws Exception {
        var store = new SessionContextStoreImpl(
            WsSessionSelectStrategyEnum.ALWAYS_LAST,
            PING_INTERVAL,
            new NoOpTaskScheduler(),
            new FutureResponseContextStoreImpl()
        );

        var session1 = getMockSession();
        var session2 = getMockSession();

        store.add("foo", session1);
        store.add("foo", session2);

        boolean closed = store.closeSession("foo", session1.getId());

        Assertions.assertTrue(closed);
        verify(session1).close();
        verify(session2, never()).close();
    }

    @Test
    public void testCloseSession_doesNotScanOtherChargeBoxIds() throws Exception {
        var store = new SessionContextStoreImpl(
            WsSessionSelectStrategyEnum.ALWAYS_LAST,
            PING_INTERVAL,
            new NoOpTaskScheduler(),
            new FutureResponseContextStoreImpl()
        );

        var session = getMockSession();

        store.add("foo", session);

        boolean closed = store.closeSession("bar", session.getId());

        Assertions.assertFalse(closed);
        verify(session, never()).close();
    }

    @Test
    public void testCloseSession_unknownSession() {
        var store = new SessionContextStoreImpl(
            WsSessionSelectStrategyEnum.ALWAYS_LAST,
            PING_INTERVAL,
            new NoOpTaskScheduler(),
            new FutureResponseContextStoreImpl()
        );

        boolean closed = store.closeSession("foo", "unknown-session");

        Assertions.assertFalse(closed);
    }

    @Test
    public void testSessionIsPingedAtTheConfiguredInterval() {
        var taskScheduler = Mockito.mock(TaskScheduler.class);
        var store = new SessionContextStoreImpl(
            WsSessionSelectStrategyEnum.ALWAYS_LAST,
            Duration.ofSeconds(30),
            taskScheduler,
            new FutureResponseContextStoreImpl()
        );

        store.add("foo", getMockSession());

        verify(taskScheduler).scheduleAtFixedRate(any(PingTask.class), any(Instant.class), eq(Duration.ofSeconds(30)));
    }

    /**
     * A session added while pinging is disabled has no schedule to cancel on the way out.
     */
    @Test
    public void testZeroIntervalDisablesPings() {
        var taskScheduler = Mockito.mock(TaskScheduler.class);
        var store = new SessionContextStoreImpl(
            WsSessionSelectStrategyEnum.ALWAYS_LAST,
            Duration.ZERO,
            taskScheduler,
            new FutureResponseContextStoreImpl()
        );

        var session = getMockSession();
        store.add("foo", session);
        store.remove("foo", session);

        Assertions.assertEquals(0, store.getSize("foo"));
        verifyNoInteractions(taskScheduler);
    }

    @Test
    public void testRejectsSubSecondInterval() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> new SessionContextStoreImpl(
            WsSessionSelectStrategyEnum.ALWAYS_LAST,
            Duration.ofMillis(500),
            new NoOpTaskScheduler(),
            new FutureResponseContextStoreImpl()
        ));
    }

    @Test
    public void testPongIsRecordedOnItsOwnSessionOnly() {
        var store = new SessionContextStoreImpl(
            WsSessionSelectStrategyEnum.ALWAYS_LAST,
            PING_INTERVAL,
            new NoOpTaskScheduler(),
            new FutureResponseContextStoreImpl()
        );
        var pongedSession = getMockSession();
        var otherSession = getMockSession();
        store.add("foo", pongedSession);
        store.add("foo", otherSession);

        store.pongReceived("foo", pongedSession);

        Assertions.assertNotNull(lastPong(store, "foo", pongedSession));
        Assertions.assertNull(lastPong(store, "foo", otherSession));
    }

    @Test
    public void testPongOfUnknownSessionIsIgnored() {
        var store = new SessionContextStoreImpl(
            WsSessionSelectStrategyEnum.ALWAYS_LAST,
            PING_INTERVAL,
            new NoOpTaskScheduler(),
            new FutureResponseContextStoreImpl()
        );
        var session = getMockSession();
        store.add("foo", session);

        store.pongReceived("foo", getMockSession());
        store.pongReceived("bar", session);

        Assertions.assertNull(lastPong(store, "foo", session));
        Assertions.assertNull(store.getReadOnlyMap().get("bar"));
    }

    private static DateTime lastPong(SessionContextStore store, String chargeBoxId, WebSocketSession session) {
        return store.getReadOnlyMap().get(chargeBoxId).stream()
            .filter(context -> context.getSession().getId().equals(session.getId()))
            .findFirst()
            .orElseThrow()
            .getLastPong();
    }

    private static JettyWebSocketSession getMockSession() {
        JettyWebSocketSession session = Mockito.mock(JettyWebSocketSession.class);
        when(session.isOpen()).thenReturn(true);
        when(session.getId()).thenReturn(UUID.randomUUID().toString());
        return session;
    }
}
