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

import de.rwth.idsg.steve.ocpp.task.GetConfigurationTask;
import de.rwth.idsg.steve.service.ChargePointService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.MutablePropertyValues;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.web.bind.WebDataBinder;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.mockito.Mockito.mock;

public class GetConfigurationParamsTest {

    @Test
    public void json_duplicatesAreDropped_orderIsKept() {
        var params = read("""
            { "confKeyList": ["zeta", "alpha", "zeta", "mid"] }
            """);

        Assertions.assertEquals(List.of("zeta", "alpha", "mid"), List.copyOf(params.getConfKeyList()));
    }

    @Test
    public void form_duplicatesAreDropped_orderIsKept() {
        var params = new GetConfigurationParams();
        var binder = new WebDataBinder(params);
        binder.setConversionService(new ApplicationConversionService());

        var values = new MutablePropertyValues();
        values.add("confKeyList", new String[]{"zeta", "alpha", "zeta", "mid"});
        binder.bind(values);

        Assertions.assertFalse(binder.getBindingResult().hasErrors());
        Assertions.assertEquals(List.of("zeta", "alpha", "mid"), List.copyOf(params.getConfKeyList()));
    }

    /**
     * The keys that are sent to the station: a key can be repeated within the custom ones, or be given in both inputs
     */
    @Test
    public void request_hasEveryKeyOnce() {
        var params = read("""
            {
              "chargeBoxIdList": ["station"],
              "confKeyList": ["b", "a", "b"],
              "commaSeparatedCustomConfKeys": "custom, a, custom"
            }
            """);
        var task = new GetConfigurationTask(params, mock(ChargePointService.class));

        Assertions.assertEquals(List.of("b", "a", "custom"), task.getOcpp15Request().getKey());
        Assertions.assertEquals(List.of("b", "a", "custom"), task.getOcpp16Request().getKey());
    }

    /**
     * No keys means: ask for all of them
     */
    @ParameterizedTest
    @ValueSource(strings = {
        "{}",
        "{ \"confKeyList\": null, \"commaSeparatedCustomConfKeys\": null }"
    })
    public void missingOrNullKeys_areEmpty(String json) {
        var params = read(json);

        Assertions.assertTrue(params.getConfKeyList().isEmpty());
        Assertions.assertTrue(params.getAllKeys().isEmpty());
    }

    private static GetConfigurationParams read(String json) {
        return JsonMapper.shared().readValue(json, GetConfigurationParams.class);
    }
}
