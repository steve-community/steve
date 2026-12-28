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
package de.rwth.idsg.steve.web.api;

import de.rwth.idsg.steve.repository.ChargingProfileRepository;
import de.rwth.idsg.steve.web.dto.ChargingProfileForm;
import ocpp.cp._2015._10.ChargingProfileKindType;
import ocpp.cp._2015._10.ChargingProfilePurposeType;
import org.joda.time.DateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
public class ChargingProfileRestControllerTest {

    private static final DateTime START = DateTime.parse("2026-12-28T09:13:00.000Z");

    @Mock
    private ChargingProfileRepository chargingProfileRepository;

    private MockMvc mockMvc;

    @BeforeEach
    public void setup() {
        // Spring Boot registers all modules on the classpath. The enum names used by clients (TxProfile) need that.
        JsonMapper objectMapper = JsonMapper.builder().findAndAddModules().build();
        mockMvc = MockMvcBuilders.standaloneSetup(new ChargingProfileRestController(chargingProfileRepository))
            .setControllerAdvice(new ApiControllerAdvice())
            .setMessageConverters(new JacksonJsonHttpMessageConverter(objectMapper))
            .build();
    }

    @Test
    @DisplayName("POST: UTC start schedule reaches the form, other fields unchanged")
    public void createWithUtcStartSchedule() throws Exception {
        ChargingProfileForm form = createAndCapture("ChargePointMaxProfile", "Absolute", ", \"startSchedule\": \"2026-12-28T09:13:00Z\"");

        assertEquals(START.getMillis(), form.getStartSchedule().getMillis());
        assertEquals(ChargingProfilePurposeType.CHARGE_POINT_MAX_PROFILE, form.getChargingProfilePurpose());
        assertEquals(ChargingProfileKindType.ABSOLUTE, form.getChargingProfileKind());
        assertEquals(0, form.getStackLevel());
        assertEquals(0, BigDecimal.ZERO.compareTo(form.getSchedulePeriods().getFirst().getPowerLimit()));
        assertNull(form.getSchedulePeriods().getFirst().getNumberPhases());
    }

    @Test
    @DisplayName("POST: start schedule with another offset is the same instant")
    public void createWithOffsetStartSchedule() throws Exception {
        ChargingProfileForm form = createAndCapture("ChargePointMaxProfile", "Absolute", ", \"startSchedule\": \"2026-12-28T14:43:00+05:30\"");

        assertEquals(START.getMillis(), form.getStartSchedule().getMillis());
    }

    @Test
    @DisplayName("POST: start schedule stays optional")
    public void createWithoutStartSchedule() throws Exception {
        assertNull(createAndCapture("TxProfile", "Relative", "").getStartSchedule());
    }

    @Test
    @DisplayName("POST: null start schedule is the same as leaving it out")
    public void createWithNullStartSchedule() throws Exception {
        assertNull(createAndCapture("TxProfile", "Relative", ", \"startSchedule\": null").getStartSchedule());
    }

    @Test
    @DisplayName("POST: malformed start schedule is a bad request, nothing is saved")
    public void createWithMalformedStartSchedule() throws Exception {
        mockMvc.perform(post("/api/v1/chargingProfiles")
                .contentType("application/json")
                .content(body("ChargePointMaxProfile", "Absolute", ", \"startSchedule\": \"tomorrow\"")))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400));

        verifyNoInteractions(chargingProfileRepository);
    }

    private ChargingProfileForm createAndCapture(String purpose, String kind, String extra) throws Exception {
        when(chargingProfileRepository.add(any())).thenReturn(7);

        mockMvc.perform(post("/api/v1/chargingProfiles")
                .contentType("application/json")
                .content(body(purpose, kind, extra)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.chargingProfilePk").value(7));

        ArgumentCaptor<ChargingProfileForm> captor = ArgumentCaptor.forClass(ChargingProfileForm.class);
        verify(chargingProfileRepository).add(captor.capture());
        return captor.getValue();
    }

    private static String body(String purpose, String kind, String extra) {
        return """
            {
              "stackLevel": 0,
              "chargingProfilePurpose": "%s",
              "chargingProfileKind": "%s",
              "chargingRateUnit": "A",
              "schedulePeriods": [{"startPeriodInSeconds": 0, "powerLimit": 0.0}]%s
            }
            """.formatted(purpose, kind, extra);
    }
}
