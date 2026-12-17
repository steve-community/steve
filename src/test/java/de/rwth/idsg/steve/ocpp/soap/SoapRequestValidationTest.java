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
package de.rwth.idsg.steve.ocpp.soap;

import de.rwth.idsg.steve.config.OcppConfiguration;
import de.rwth.idsg.steve.config.SteveProperties;
import de.rwth.idsg.steve.ocpp.OcppVersion;
import de.rwth.idsg.steve.repository.OcppServerRepository;
import de.rwth.idsg.steve.repository.dto.ChargePointRegistration;
import de.rwth.idsg.steve.service.CentralSystemService16_Service;
import de.rwth.idsg.steve.service.ChargePointActivityService;
import de.rwth.idsg.steve.service.ChargePointService;
import de.rwth.idsg.steve.web.validation.ChargeBoxIdValidator;
import ocpp.cs._2015._10.RegistrationStatus;
import ocpp.cs._2015._10.StatusNotificationResponse;
import org.apache.cxf.bus.extension.ExtensionManagerBus;
import org.apache.cxf.transport.servlet.CXFNonSpringServlet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mockito;
import org.springframework.core.task.TaskExecutor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletConfig;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;

/**
 * Sends requests as a station to our SOAP endpoints to check how they are processed.
 */
public class SoapRequestValidationTest {

    private static final String CHARGE_BOX_ID = "CP";
    private static final String CONNECTOR_AND_ERROR = "<connectorId>1</connectorId><errorCode>NoError</errorCode>";

    private final CentralSystemService16_Service service = Mockito.mock(CentralSystemService16_Service.class);
    private final ChargePointRegistration registration = Mockito.mock(ChargePointRegistration.class);
    private final ExtensionManagerBus bus = new ExtensionManagerBus();
    private final CXFNonSpringServlet servlet = new CXFNonSpringServlet();

    @BeforeEach
    public void startEndpoints() throws Exception {
        servlet.setBus(bus);
        servlet.init(new MockServletConfig());

        var chargePointService = Mockito.mock(ChargePointService.class);
        Mockito.when(chargePointService.getRegistration(CHARGE_BOX_ID)).thenReturn(Optional.of(registration));
        Mockito.when(registration.registrationStatus()).thenReturn(RegistrationStatus.ACCEPTED);
        Mockito.when(service.statusNotification(any(), any())).thenReturn(new StatusNotificationResponse());

        var config = new OcppConfiguration(bus, new MessageHeaderInterceptor(
            Mockito.mock(OcppServerRepository.class),
            chargePointService,
            Mockito.mock(ChargePointActivityService.class),
            new ChargeBoxIdValidator(),
            Mockito.mock(TaskExecutor.class)
        ));
        config.routerEndpoint(List.of(
            config.ocpp12Endpoint(new CentralSystemService12_SoapServer(service)),
            config.ocpp15Endpoint(new CentralSystemService15_SoapServer(service)),
            config.ocpp16Endpoint(new CentralSystemService16_SoapServer(service))
        ));
    }

    @AfterEach
    public void stopEndpoints() {
        servlet.destroy();
        bus.shutdown(true);
    }

    @ParameterizedTest
    @EnumSource(OcppVersion.class)
    public void testValidRequest(OcppVersion version) throws Exception {
        var response = sendStatusNotification(version, CONNECTOR_AND_ERROR + "<status>Available</status>");

        Assertions.assertEquals(200, response.getStatus());
        Assertions.assertTrue(response.getContentAsString().contains("statusNotificationResponse"));
        Mockito.verify(service).statusNotification(any(), eq(CHARGE_BOX_ID));
    }

    @ParameterizedTest
    @EnumSource(OcppVersion.class)
    public void testMissingStatus(OcppVersion version) throws Exception {
        assertRejected(sendStatusNotification(version, CONNECTOR_AND_ERROR), "status: must not be null");
    }

    @ParameterizedTest
    @EnumSource(OcppVersion.class)
    public void testUnknownStatus(OcppVersion version) throws Exception {
        assertRejected(
            sendStatusNotification(version, CONNECTOR_AND_ERROR + "<status>Foo</status>"), "status: must not be null"
        );
    }

    /**
     * A station, which is not allowed to send messages, should not get any feedback about their content.
     */
    @ParameterizedTest
    @EnumSource(OcppVersion.class)
    public void testInvalidRequestOfRejectedStation(OcppVersion version) throws Exception {
        Mockito.when(registration.registrationStatus()).thenReturn(RegistrationStatus.REJECTED);

        assertRejected(sendStatusNotification(version, CONNECTOR_AND_ERROR), "SecurityError");
    }

    private void assertRejected(MockHttpServletResponse response, String expectedFault) throws Exception {
        var content = response.getContentAsString();
        Assertions.assertTrue(content.contains(expectedFault), content);
        Mockito.verifyNoInteractions(service);
    }

    private MockHttpServletResponse sendStatusNotification(OcppVersion version, String content) throws Exception {
        String namespace = switch (version) {
            case V_12 -> "urn://Ocpp/Cs/2010/08/";
            case V_15 -> "urn://Ocpp/Cs/2012/06/";
            case V_16 -> "urn://Ocpp/Cs/2015/10/";
        };

        String body = """
            <s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope">
              <s:Header><chargeBoxIdentity xmlns="%1$s">%2$s</chargeBoxIdentity></s:Header>
              <s:Body><statusNotificationRequest xmlns="%1$s">%3$s</statusNotificationRequest></s:Body>
            </s:Envelope>
            """.formatted(namespace, CHARGE_BOX_ID, content);

        var request = new MockHttpServletRequest("POST", SteveProperties.ROUTER_ENDPOINT_PATH);
        request.setPathInfo(SteveProperties.ROUTER_ENDPOINT_PATH);
        request.setContentType("application/soap+xml; charset=utf-8");
        request.setContent(body.getBytes(StandardCharsets.UTF_8));

        var response = new MockHttpServletResponse();
        servlet.service(request, response);
        return response;
    }
}
