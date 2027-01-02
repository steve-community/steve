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

import de.rwth.idsg.steve.SteveException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.web.socket.WebSocketSession;

/**
 * https://github.com/steve-community/steve/issues/2219
 */
public class IncomingMessageIdStoreTest {

    private static final String SESSION_ID = "session-1";

    private IncomingMessageIdStore store;

    @BeforeEach
    public void setup() {
        WebSocketSession session = Mockito.mock(WebSocketSession.class);
        Mockito.when(session.getId()).thenReturn(SESSION_ID);

        store = new IncomingMessageIdStore(2);
        store.addSession(session);
    }

    @Test
    public void unknownSessionStopsProcessing() {
        Assertions.assertNull(store.registerIncomingCallId("nope", "msg-1"));
    }

    @Test
    public void duplicateMessageIdIsReported() {
        Assertions.assertTrue(store.registerIncomingCallId(SESSION_ID, "msg-1"));
        Assertions.assertFalse(store.registerIncomingCallId(SESSION_ID, "msg-1"));
        Assertions.assertTrue(store.registerIncomingCallId(SESSION_ID, "msg-2"));
    }

    @Test
    public void capExceededThrowsAndSetStaysBounded() {
        Assertions.assertTrue(store.registerIncomingCallId(SESSION_ID, "msg-1"));
        Assertions.assertTrue(store.registerIncomingCallId(SESSION_ID, "msg-2"));

        // The set is at capacity: a new unique message id must throw, also on every retry.
        // The rejected id must not be added silently before the check (issue #2219), otherwise
        // the first throw would let the set grow past the cap and later duplicates of the
        // rejected id would return false instead of keeping the session in the error state.
        Assertions.assertThrows(SteveException.class, () -> store.registerIncomingCallId(SESSION_ID, "msg-3"));
        Assertions.assertThrows(SteveException.class, () -> store.registerIncomingCallId(SESSION_ID, "msg-3"));

        // duplicates are still detected as duplicates, and the set did not grow
        Assertions.assertFalse(store.registerIncomingCallId(SESSION_ID, "msg-1"));
    }
}
