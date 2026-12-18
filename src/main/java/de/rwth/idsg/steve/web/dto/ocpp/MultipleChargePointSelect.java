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
package de.rwth.idsg.steve.web.dto.ocpp;

import de.rwth.idsg.steve.web.validation.ChargeBoxId;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import jakarta.validation.constraints.NotEmpty;

import java.util.Collections;
import java.util.List;

/**
 * @author Sevket Goekay <sevketgokay@gmail.com>
 * @since 29.12.2014
 */
@Getter
@Setter
public class MultipleChargePointSelect implements ChargePointSelection {

    /**
     * The stations selected by the user, both in the web pages and in the APIs. Everything else about them (protocol,
     * endpoint address) is looked up by SteVe before the operation starts.
     */
    @ArraySchema(
        // Schema for the ARRAY itself
        arraySchema = @Schema(
            description = "Should contain at least 1 element",
            requiredMode = Schema.RequiredMode.REQUIRED
        ),
        // Schema for the ITEMS inside the array
        schema = @Schema(
            description = "The identifier of the chargebox (i.e. charging station)"
        ),
        minItems = 1
    )
    @NotEmpty(message = "Please select at least 1 charge point")
    private List<@ChargeBoxId String> chargeBoxIdList = Collections.emptyList();

    /**
     * Without duplicates, in the order of the selection
     */
    @Override
    public void setChargeBoxIdList(List<String> chargeBoxIdList) {
        this.chargeBoxIdList = ChargePointSelection.deduplicate(chargeBoxIdList);
    }
}
