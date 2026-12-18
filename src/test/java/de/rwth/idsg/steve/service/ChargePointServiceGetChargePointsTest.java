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
package de.rwth.idsg.steve.service;

import de.rwth.idsg.steve.config.SteveProperties;
import de.rwth.idsg.steve.ocpp.OcppProtocol;
import de.rwth.idsg.steve.ocpp.OcppVersion;
import de.rwth.idsg.steve.ocpp.ws.SessionContextStore;
import de.rwth.idsg.steve.ocpp.ws.SessionContextStoreHolder;
import de.rwth.idsg.steve.repository.ChargePointRepository;
import de.rwth.idsg.steve.repository.GenericRepository;
import de.rwth.idsg.steve.repository.dto.ChargePointSelect;
import ocpp.cs._2015._10.RegistrationStatus;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@link ChargePointService#getChargePoints(OcppVersion, List, List)} looks in the JSON session store (memory) first,
 * and asks the database only if not all stations were found there.
 */
@ExtendWith(MockitoExtension.class)
public class ChargePointServiceGetChargePointsTest {

    private static final OcppVersion VERSION = OcppVersion.V_16;
    private static final List<RegistrationStatus> STATUS_FILTER = List.of(RegistrationStatus.ACCEPTED);
    private static final List<String> DB_STATUS_FILTER = List.of(RegistrationStatus.ACCEPTED.value());

    @Mock private ApplicationEventPublisher applicationEventPublisher;
    @Mock private ChargePointRepository chargePointRepository;
    @Mock private GenericRepository genericRepository;
    @Mock private SteveProperties steveProperties;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private SessionContextStoreHolder sessionContextStoreHolder;
    @Mock private SessionContextStore sessionContextStore;
    @Mock private ChargePointActivityService chargePointActivityService;

    private ChargePointService service;

    @BeforeEach
    public void setup() {
        service = new ChargePointService(applicationEventPublisher, chargePointRepository, genericRepository,
            steveProperties, passwordEncoder, chargePointActivityService, sessionContextStoreHolder);
        when(sessionContextStoreHolder.getOrCreate(VERSION)).thenReturn(sessionContextStore);
    }

    @Test
    public void allConnectedViaJson_noDatabaseAccess() {
        jsonConnected("json-1", "json-2");

        var result = service.getChargePoints(VERSION, STATUS_FILTER, List.of("json-1", "json-2"));

        Assertions.assertEquals(List.of("json-1", "json-2"), ids(result));
        result.forEach(cps -> Assertions.assertEquals(OcppProtocol.V_16_JSON, cps.getOcppProtocol()));
        verifyNoInteractions(chargePointRepository);
    }

    @Test
    public void someConnectedViaJson_databaseIsAsked() {
        jsonConnected("json-1");
        when(chargePointRepository.getChargePointSelect(eq(OcppProtocol.V_16_SOAP), eq(DB_STATUS_FILTER), eq(List.of("json-1", "soap-1"))))
            .thenReturn(List.of(new ChargePointSelect(OcppProtocol.V_16_SOAP, "soap-1", "http://soap-1")));

        var result = service.getChargePoints(VERSION, STATUS_FILTER, List.of("json-1", "soap-1"));

        // SOAP stations come first, as before
        Assertions.assertEquals(List.of("soap-1", "json-1"), ids(result));
        Assertions.assertEquals(OcppProtocol.V_16_SOAP, result.get(0).getOcppProtocol());
        Assertions.assertEquals(OcppProtocol.V_16_JSON, result.get(1).getOcppProtocol());
    }

    @Test
    public void noneConnectedViaJson_databaseIsAskedForAll() {
        jsonConnected();
        when(chargePointRepository.getChargePointSelect(eq(OcppProtocol.V_16_SOAP), eq(DB_STATUS_FILTER), eq(List.of("soap-1", "soap-2"))))
            .thenReturn(List.of());

        var result = service.getChargePoints(VERSION, STATUS_FILTER, List.of("soap-1", "soap-2"));

        Assertions.assertTrue(result.isEmpty());
    }

    /**
     * An empty filter means "all stations": the database must be asked without a filter, and the JSON stations are
     * those with an open session.
     */
    @Test
    public void emptyFilter_returnsAllStations() {
        when(sessionContextStore.getChargeBoxIdList()).thenReturn(List.of("json-1"));
        when(chargePointRepository.getChargePointSelect(eq(OcppProtocol.V_16_SOAP), eq(DB_STATUS_FILTER), eq(List.of())))
            .thenReturn(List.of(new ChargePointSelect(OcppProtocol.V_16_SOAP, "soap-1", "http://soap-1")));

        var result = service.getChargePoints(VERSION, STATUS_FILTER, List.of());

        Assertions.assertEquals(List.of("soap-1", "json-1"), ids(result));
        verify(chargePointRepository).getChargePointSelect(any(), any(), eq(List.of()));
    }

    private void jsonConnected(String... chargeBoxIds) {
        var connected = Set.of(chargeBoxIds);
        when(sessionContextStore.getSize(anyString())).thenAnswer(inv -> connected.contains(inv.<String>getArgument(0)) ? 1 : 0);
    }

    private static List<String> ids(List<ChargePointSelect> list) {
        return list.stream().map(ChargePointSelect::getChargeBoxId).toList();
    }
}
