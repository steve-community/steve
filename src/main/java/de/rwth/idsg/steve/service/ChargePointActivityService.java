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

import de.rwth.idsg.steve.repository.dto.ChargeBoxActivity;

import java.util.Collection;
import java.util.Map;

/**
 * Tracks when we last received an OCPP message and a WebSocket pong from each station.
 *
 * @see <a href="https://github.com/steve-community/steve/issues/2164">Issue 2164</a>
 */
public interface ChargePointActivityService {

    /**
     * To be called for every OCPP message of a station that is in the database. Never for an unknown station,
     * otherwise any caller could fill an implementation that keeps state with made-up ids.
     */
    void ocppMessageReceived(String chargeBoxId);

    void pongReceived(String chargeBoxId);

    /**
     * The activity of each of the given stations, with {@link ChargeBoxActivity#NONE} for what is not known.
     */
    Map<String, ChargeBoxActivity> getLatestActivity(Collection<String> chargeBoxIds);
}
