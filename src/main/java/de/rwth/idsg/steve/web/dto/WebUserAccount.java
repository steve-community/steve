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

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.Set;

public final class WebUserAccount {

    private WebUserAccount() {
    }

    @Schema(name = "WebUserOverview")
    public record Overview(int id, String username, boolean enabled, boolean apiAccess, List<String> authorities) {
    }

    @Schema(name = "WebUserPage")
    public record Page(
        List<Overview> items,
        @Schema(types = {"integer", "null"}, format = "int32",
            description = "Pass this value as after for the next page. Null on the last page.")
        Integer nextAfter
    ) {
    }

    @Schema(name = "WebUserCreate")
    public record Create(
        String username,
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        @Schema(accessMode = Schema.AccessMode.WRITE_ONLY) String password,
        @NotNull Boolean enabled,
        @NotNull Boolean apiAccess,
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        @Schema(accessMode = Schema.AccessMode.WRITE_ONLY) String apiPassword,
        Set<String> authorities
    ) {
    }

    @Schema(name = "WebUserUpdate")
    public record Update(
        @NotNull Boolean enabled,
        @NotNull Boolean apiAccess,
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        @Schema(accessMode = Schema.AccessMode.WRITE_ONLY) String apiPassword,
        Set<String> authorities
    ) {
    }

    @Schema(name = "WebUserRotatePassword")
    public record RotatePassword(
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        @Schema(accessMode = Schema.AccessMode.WRITE_ONLY) String password,
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        @Schema(accessMode = Schema.AccessMode.WRITE_ONLY) String apiPassword
    ) {
    }
}
