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

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import java.util.LinkedHashSet;
import java.util.SequencedSet;

import static de.rwth.idsg.steve.config.ApiDocsConfiguration.ConfigurationKeyEnum_Read_Keys;
import static de.rwth.idsg.steve.utils.StringUtils.splitByComma;

/**
 * @author Sevket Goekay <sevketgokay@gmail.com>
 * @since 02.01.2015
 */
@Setter
@Getter
public class GetConfigurationParams extends MultipleChargePointSelect {

    // An explicit null in JSON is the same as a missing list: empty
    @JsonSetter(nulls = Nulls.SKIP)
    @ArraySchema(
        arraySchema = @Schema(description = """
            List of Configuration Keys predefined by Ocpp.
            The documented keys are the superset of all keys defined in Ocpp versions 1.2, 1.5 and 1.6.
            Therefore, not all possible keys apply to all Ocpp versions.
            """),
        schema = @Schema(ref = ConfigurationKeyEnum_Read_Keys)
    )
    private SequencedSet<String> confKeyList = new LinkedHashSet<>();

    @Schema(description = "Comma separated sequence of Custom Configuration Keys")
    private String commaSeparatedCustomConfKeys;

    /**
     * The predefined keys, then the custom ones. A key that is given in both is contained only once.
     */
    @JsonIgnore
    public SequencedSet<String> getAllKeys() {
        var allKeys = new LinkedHashSet<>(confKeyList);
        allKeys.addAll(splitByComma(commaSeparatedCustomConfKeys));
        return allKeys;
    }
}
