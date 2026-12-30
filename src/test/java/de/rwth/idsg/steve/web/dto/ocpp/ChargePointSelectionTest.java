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

import jakarta.validation.Validation;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

/**
 * The binding of the web forms is tested in OcppControllerStationSelectionTest
 */
public class ChargePointSelectionTest {

    @Test
    public void json_duplicatesAreDropped_orderIsKept() {
        var params = read(MultipleChargePointSelect.class, """
            ["zeta", "b;1", "a,2", "zeta", "alpha"]""");

        Assertions.assertEquals(List.of("zeta", "b;1", "a,2", "alpha"), List.copyOf(params.getChargeBoxIdList()));
        Assertions.assertTrue(isValid(params));
    }

    @Test
    public void json_sameStationTwice_isOneStation() {
        Assertions.assertTrue(isValid(read(SingleChargePointSelect.class, """
            ["station", "station"]""")));
        Assertions.assertFalse(isValid(read(SingleChargePointSelect.class, """
            ["station-a", "station-b"]""")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"[]", "null", "[\" space\"]"})
    public void json_invalidSelections(String json) {
        Assertions.assertFalse(isValid(read(MultipleChargePointSelect.class, json)));
        Assertions.assertFalse(isValid(read(SingleChargePointSelect.class, json)));
    }

    @Test
    public void json_hasOnlyTheList() {
        var params = new MultipleChargePointSelect();
        params.selectStations("b", "a", "b");

        Assertions.assertEquals("""
            {"chargeBoxIdList":["b","a"]}""", JsonMapper.shared().writeValueAsString(params));
    }

    private static <T> T read(Class<T> clazz, String chargeBoxIdList) {
        return JsonMapper.shared().readValue("{\"chargeBoxIdList\": " + chargeBoxIdList + "}", clazz);
    }

    private static boolean isValid(Object params) {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            return factory.getValidator().validate(params).isEmpty();
        }
    }
}
