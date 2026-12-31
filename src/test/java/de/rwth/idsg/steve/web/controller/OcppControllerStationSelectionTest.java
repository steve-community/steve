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
package de.rwth.idsg.steve.web.controller;

import de.rwth.idsg.steve.config.SteveProperties;
import de.rwth.idsg.steve.service.ChargePointService;
import de.rwth.idsg.steve.service.ChargePointServiceClient;
import de.rwth.idsg.steve.service.OcppTagService;
import de.rwth.idsg.steve.web.GlobalControllerAdvice;
import de.rwth.idsg.steve.web.dto.ocpp.ResetParams;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * The web pages send the selected stations as chargeBoxIds, which must arrive as they are, whatever characters they
 * contain. See https://github.com/steve-community/steve/issues/2203
 */
public class OcppControllerStationSelectionTest {

    private ChargePointServiceClient chargePointServiceClient;
    private MockMvc mockMvc;

    @BeforeEach
    public void setUp() {
        chargePointServiceClient = mock(ChargePointServiceClient.class);
        var controller = new Ocpp12Controller(mock(OcppTagService.class), mock(ChargePointService.class), chargePointServiceClient);
        var advice = new GlobalControllerAdvice(mock(SteveProperties.class, Answers.RETURNS_DEEP_STUBS));
        mockMvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(advice).build();
    }

    @Test
    public void idWithSemicolon() throws Exception {
        assertEquals(List.of("station;1"), postReset("station;1"));
    }

    @Test
    public void idWithComma() throws Exception {
        assertEquals(List.of("station,1"), postReset("station,1"));
    }

    @Test
    public void multipleIds() throws Exception {
        assertEquals(List.of("station;1", "station,2"), postReset("station;1", "station,2"));
    }

    @Test
    public void duplicateIds() throws Exception {
        assertEquals(List.of("station;1", "station,2"), postReset("station;1", "station,2", "station;1"));
    }

    @Test
    public void noneSelected() throws Exception {
        mockMvc.perform(post("/manager/operations/v1.2/Reset").param("resetType", "SOFT"))
            .andExpect(view().name("op12/Reset"));
        verifyNoInteractions(chargePointServiceClient);
    }

    /**
     * The browser sends this marker (rendered by Thymeleaf for a multi-select) without a value, when nothing is selected
     */
    @Test
    public void noneSelected_withFieldMarker() throws Exception {
        mockMvc.perform(post("/manager/operations/v1.2/Reset").param("resetType", "SOFT").param("_chargeBoxIdList", "1"))
            .andExpect(view().name("op12/Reset"));
        verifyNoInteractions(chargePointServiceClient);
    }

    private List<String> postReset(String... chargeBoxIds) throws Exception {
        when(chargePointServiceClient.reset(any())).thenReturn(7);

        mockMvc.perform(post("/manager/operations/v1.2/Reset").param("resetType", "SOFT").param("chargeBoxIdList", chargeBoxIds))
            .andExpect(redirectedUrl("/manager/operations/tasks/7"));

        var captor = ArgumentCaptor.forClass(ResetParams.class);
        verify(chargePointServiceClient).reset(captor.capture());
        return List.copyOf(captor.getValue().getChargeBoxIdList());
    }
}
