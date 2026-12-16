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
package de.rwth.idsg.steve.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import de.rwth.idsg.steve.ocpp.OcppVersion;
import lombok.Builder;
import lombok.Getter;
import lombok.ToString;
import org.joda.time.DateTime;

/**
 * @author Sevket Goekay <sevketgokay@gmail.com>
 * @since 25.03.2015
 */
@Getter
@Builder
@ToString
public final class OcppJsonStatus {
    private final String sessionId;
    private final Integer chargeBoxPk;
    private final String chargeBoxId;
    private final OcppVersion version;

    @JsonProperty("connectedSince")
    private final DateTime connectedSinceDT;
    @JsonIgnore
    private final String connectedSince;
    @JsonIgnore
    private final String connectionDuration;

    // The last OCPP message of any kind from the station (see ChargePointActivityService)
    @JsonProperty("lastHeartbeat")
    private final DateTime lastHeartbeatDT;
    @JsonIgnore
    private final String lastHeartbeat;

    // The last WebSocket pong on this session
    @JsonProperty("lastPong")
    private final DateTime lastPongDT;
    @JsonIgnore
    private final String lastPong;
}
