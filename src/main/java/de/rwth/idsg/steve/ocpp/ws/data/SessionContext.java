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
package de.rwth.idsg.steve.ocpp.ws.data;

import lombok.Getter;
import org.jetbrains.annotations.Nullable;
import lombok.RequiredArgsConstructor;
import org.joda.time.DateTime;
import org.springframework.web.socket.WebSocketSession;

import java.util.concurrent.ScheduledFuture;

/**
 * @author Sevket Goekay <sevketgokay@gmail.com>
 * @since 25.03.2015
 */
@Getter
@RequiredArgsConstructor
public class SessionContext {
    private final WebSocketSession session;
    /** Null when the operator disabled server-side pinging. */
    @Nullable
    private final ScheduledFuture<?> pingSchedule;
    private final DateTime openSince;

    /**
     * When we last received a WebSocket pong on this session. Kept here and not with the station, because a
     * station can have more than one session, and a pong says something about one of them only. Null until the
     * first pong.
     */
    @Nullable
    private volatile DateTime lastPong;

    public void pongReceived() {
        lastPong = DateTime.now();
    }
}
