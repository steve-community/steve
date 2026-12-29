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
package de.rwth.idsg.steve.ocpp.task;

import de.rwth.idsg.steve.service.OcppTagService;
import de.rwth.idsg.steve.web.dto.ocpp.SendLocalListParams;
import ocpp.cp._2015._10.AuthorizationData;
import ocpp.cp._2015._10.AuthorizationStatus;
import ocpp.cp._2015._10.IdTagInfo;
import ocpp.cp._2015._10.UpdateType;
import org.joda.time.DateTime;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mockito;
import tools.jackson.databind.json.JsonMapper;

import jakarta.xml.ws.Response;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class SendLocalListTaskTest {

    @Test
    public void testOcpp16DifferentialDuplicatesNeverReachTheWire() {
        // as it arrives from the API
        var params = JsonMapper.shared().readValue("""
            {
              "listVersion": 7,
              "updateType": "DIFFERENTIAL",
              "deleteList": ["dup-tag", "dup-tag", "other-tag"],
              "addUpdateList": ["kept-tag", "kept-tag"]
            }
            """, SendLocalListParams.class);

        var ocppTagService = Mockito.mock(OcppTagService.class);
        Mockito.when(ocppTagService.getAuthData(Set.of("kept-tag")))
               .thenReturn(List.of(new AuthorizationData().withIdTag("kept-tag")));

        var request = new SendLocalListTask(params, ocppTagService).getOcpp16Request();

        // the station must see each tag exactly once
        var idTags = request.getLocalAuthorizationList().stream()
                            .map(AuthorizationData::getIdTag)
                            .toList();
        Assertions.assertEquals(List.of("dup-tag", "other-tag", "kept-tag"), idTags);
    }

    @Test
    public void testOcpp15DifferentialDelete() {
        var params = differentialParams();
        params.setDeleteList(new LinkedHashSet<>(List.of("deleted-tag")));

        var request = new SendLocalListTask(params, Mockito.mock(OcppTagService.class)).getOcpp15Request();

        Assertions.assertEquals(7, request.getListVersion());
        Assertions.assertEquals(ocpp.cp._2012._06.UpdateType.DIFFERENTIAL, request.getUpdateType());

        var list = request.getLocalAuthorisationList();
        Assertions.assertEquals(1, list.size());
        Assertions.assertEquals("deleted-tag", list.get(0).getIdTag());
        // a missing IdTagInfo tells the station to delete the idTag
        Assertions.assertNull(list.get(0).getIdTagInfo());
    }

    @Test
    public void testOcpp15DifferentialAddUpdate() {
        var expiryDate = DateTime.parse("2030-01-01T00:00:00Z");
        var authData = new AuthorizationData()
            .withIdTag("updated-tag")
            .withIdTagInfo(new IdTagInfo()
                .withParentIdTag("parent-tag")
                .withExpiryDate(expiryDate)
                .withStatus(AuthorizationStatus.BLOCKED));

        var params = differentialParams();
        params.setAddUpdateList(new LinkedHashSet<>(List.of("updated-tag")));

        var ocppTagService = Mockito.mock(OcppTagService.class);
        Mockito.when(ocppTagService.getAuthData(params.getAddUpdateList())).thenReturn(List.of(authData));

        var list = new SendLocalListTask(params, ocppTagService).getOcpp15Request().getLocalAuthorisationList();

        Assertions.assertEquals(1, list.size());
        Assertions.assertEquals("updated-tag", list.get(0).getIdTag());

        var idTagInfo = list.get(0).getIdTagInfo();
        Assertions.assertEquals("parent-tag", idTagInfo.getParentIdTag());
        Assertions.assertEquals(expiryDate, idTagInfo.getExpiryDate());
        Assertions.assertEquals(ocpp.cp._2012._06.AuthorizationStatus.BLOCKED, idTagInfo.getStatus());
    }

    /**
     * Every status an OCPP 1.5 station can answer with must be reported as a response, not as an exception.
     * HashError does not exist in OCPP 1.6 and is mapped to Failed.
     */
    @ParameterizedTest
    @EnumSource
    @SuppressWarnings("unchecked")
    public void testOcpp15ResponseStatus(ocpp.cp._2012._06.UpdateStatus status) throws Exception {
        var params = new SendLocalListParams();
        params.setChargeBoxIdList(List.of("CP"));
        var task = new SendLocalListTask(params, Mockito.mock(OcppTagService.class));

        Response<ocpp.cp._2012._06.SendLocalListResponse> response = Mockito.mock(Response.class);
        Mockito.when(response.get()).thenReturn(new ocpp.cp._2012._06.SendLocalListResponse().withStatus(status));
        task.getOcpp15Handler("CP").handleResponse(response);

        var result = task.getResultMap().get("CP");
        String expected = (status == ocpp.cp._2012._06.UpdateStatus.HASH_ERROR) ? "Failed" : status.value();
        Assertions.assertNull(result.getErrorMessage());
        Assertions.assertEquals(expected, result.getResponse());
    }

    private static SendLocalListParams differentialParams() {
        var params = new SendLocalListParams();
        params.setListVersion(7);
        params.setUpdateType(UpdateType.DIFFERENTIAL);
        return params;
    }
}
