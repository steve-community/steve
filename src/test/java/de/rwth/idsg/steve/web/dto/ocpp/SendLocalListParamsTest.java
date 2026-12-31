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

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.MutablePropertyValues;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.web.bind.WebDataBinder;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

/**
 * The idTag lists are sets, such that duplicates in the input are dropped while binding, for both the API and the web
 * page. The order of the input is kept.
 */
public class SendLocalListParamsTest {

    @Test
    public void json_duplicatesAreDropped() {
        var params = JsonMapper.shared().readValue("""
            {
              "deleteList": ["zeta", "alpha", "zeta", "mid"],
              "addUpdateList": ["b", "a", "b"]
            }
            """, SendLocalListParams.class);

        Assertions.assertEquals(List.of("zeta", "alpha", "mid"), List.copyOf(params.getDeleteList()));
        Assertions.assertEquals(List.of("b", "a"), List.copyOf(params.getAddUpdateList()));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{}",
        "{ \"deleteList\": null, \"addUpdateList\": null }"
    })
    public void json_missingOrNullListsAreEmpty(String json) {
        var params = JsonMapper.shared().readValue(json, SendLocalListParams.class);

        Assertions.assertTrue(params.getDeleteList().isEmpty());
        Assertions.assertTrue(params.getAddUpdateList().isEmpty());
        Assertions.assertTrue(params.isDisjoint());
    }

    @Test
    public void form_duplicatesAreDropped() {
        var params = new SendLocalListParams();
        var binder = new WebDataBinder(params);
        binder.setConversionService(new ApplicationConversionService());

        var values = new MutablePropertyValues();
        values.add("deleteList", new String[]{"zeta", "alpha", "zeta", "mid"});
        values.add("addUpdateList", "single");
        binder.bind(values);

        Assertions.assertFalse(binder.getBindingResult().hasErrors());
        Assertions.assertEquals(List.of("zeta", "alpha", "mid"), List.copyOf(params.getDeleteList()));
        Assertions.assertEquals(List.of("single"), List.copyOf(params.getAddUpdateList()));
    }
}
