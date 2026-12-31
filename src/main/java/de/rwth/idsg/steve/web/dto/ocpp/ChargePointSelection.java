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

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.SequencedSet;

/**
 * @author Sevket Goekay <sevketgokay@gmail.com>
 * @since 09.03.2018
 */
public interface ChargePointSelection {

    /**
     * The selected stations: without duplicates, in the order of the selection
     */
    SequencedSet<String> getChargeBoxIdList();

    void setChargeBoxIdList(SequencedSet<String> chargeBoxIdList);

    /**
     * Shorthand for {@link #setChargeBoxIdList(SequencedSet)}. Deliberately not named like a setter: it must not become
     * a property of the APIs and the web forms.
     */
    default void selectStations(String... chargeBoxIds) {
        setChargeBoxIdList(new LinkedHashSet<>(Arrays.asList(chargeBoxIds)));
    }
}
