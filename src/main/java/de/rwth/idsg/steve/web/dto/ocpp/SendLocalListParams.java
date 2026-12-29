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
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;
import ocpp.cp._2015._10.UpdateType;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.SequencedSet;

/**
 * @author Sevket Goekay <sevketgokay@gmail.com>
 * @since 03.01.2015
 */
@Setter
@Getter
public class SendLocalListParams extends MultipleChargePointSelect {

    @NotNull(message = "List version is required")
    private Integer listVersion;

    @NotNull(message = "Update Type is required")
    private UpdateType updateType = UpdateType.FULL;

    @NotNull
    @Schema(description = """
        If set to <code>true</code> and the update type is FULL, an empty list will be sent.
        As a result, the charge point will remove all ID Tags from its list.
        """)
    private Boolean sendEmptyListWhenFull = Boolean.FALSE;

    @Schema(description = "User ID Tags to be deleted")
    private SequencedSet<String> deleteList;

    @Schema(description = "User ID Tags to be added or updated")
    private SequencedSet<String> addUpdateList;

    @JsonIgnore
    @AssertTrue(message = "When Update Type is DIFFERENTIAL, either Add/Update or Delete list should not be empty")
    public boolean isValidWhenDifferential() {
        return UpdateType.FULL.equals(updateType) || !getDeleteList().isEmpty() || !getAddUpdateList().isEmpty();
    }

    @JsonIgnore
    @AssertTrue(message = "The Add/Update and Delete lists should have no elements in ocpp")
    public boolean isDisjoint() {
        return Collections.disjoint(getDeleteList(), getAddUpdateList());
    }

    public SequencedSet<String> getDeleteList() {
        if (deleteList == null) {
            deleteList = new LinkedHashSet<>();
        }
        return deleteList;
    }

    public SequencedSet<String> getAddUpdateList() {
        if (addUpdateList == null) {
            addUpdateList = new LinkedHashSet<>();
        }
        return addUpdateList;
    }
}
