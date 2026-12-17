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

import org.joda.time.DateTime;

import java.util.Collection;
import java.util.Map;

/**
 * Tracks the last heartbeat of each station.
 *
 * <p>The last heartbeat is the time of the last OCPP message of any kind from the station, not only of a Heartbeat
 * request: any message shows that the station is alive. The name is older than this meaning, and is kept wherever
 * the value appears: the database column {@code charge_box.last_heartbeat_timestamp}, the statistics, the charge
 * point pages and the OCPP-J status page.
 *
 * <p>A WebSocket pong is not an OCPP message and does not count. The last pong is tracked per session instead, in
 * {@link de.rwth.idsg.steve.ocpp.ws.data.SessionContext}.
 *
 * @see <a href="https://github.com/steve-community/steve/issues/2164">Issue 2164</a>
 */
public interface ChargePointActivityService {

    /**
     * To be called for every OCPP message of a station that is in the database. Never for an unknown station,
     * otherwise any caller could fill an implementation that keeps state with made-up ids.
     */
    void ocppMessageReceived(String chargeBoxId);

    /**
     * The last heartbeat of each of the given stations. A station without one is not in the map.
     */
    Map<String, DateTime> getLatestActivity(Collection<String> chargeBoxIds);
}
