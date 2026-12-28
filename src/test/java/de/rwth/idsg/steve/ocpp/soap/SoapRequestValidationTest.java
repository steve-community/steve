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
import de.rwth.idsg.steve.config.WebSocketConfiguration;
import de.rwth.idsg.steve.ocpp.OcppSecurityProfile;
import de.rwth.idsg.steve.ocpp.OcppVersion;
import de.rwth.idsg.steve.repository.OcppServerRepository;
import de.rwth.idsg.steve.repository.dto.ChargePointRegistration;
import de.rwth.idsg.steve.service.CentralSystemService16_Service;
import de.rwth.idsg.steve.service.ChargePointActivityService;
import de.rwth.idsg.steve.service.ChargePointService;
import de.rwth.idsg.steve.web.validation.ChargeBoxIdValidator;
import jakarta.servlet.ServletInputStream;
import ocpp.cs._2015._10.BootNotificationResponse;
import ocpp.cs._2015._10.RegistrationStatus;
import ocpp.cs._2015._10.StatusNotificationResponse;
import org.apache.cxf.bus.extension.ExtensionManagerBus;
import org.apache.cxf.transport.servlet.CXFNonSpringServlet;
import org.joda.time.DateTime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.mock.web.DelegatingServletInputStream;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletConfig;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;

/**
 * Sends requests as a station to our SOAP endpoints to check how they are processed.
 */
public class SoapRequestValidationTest {

    private static final String CHARGE_BOX_ID = "CP";
    private static final String CONNECTOR_AND_ERROR = "<connectorId>1</connectorId><errorCode>NoError</errorCode>";
    private static final String VALID_STATUS = CONNECTOR_AND_ERROR + "<status>Available</status>";
    // with some margin, because the parser checks the limit only once per buffer of 4000 characters
    private static final int TOO_LARGE = WebSocketConfiguration.MAX_MSG_SIZE + 10_000;

    private final CentralSystemService16_Service service = Mockito.mock(CentralSystemService16_Service.class);
    private final ChargePointRegistration registration = Mockito.mock(ChargePointRegistration.class);
    private final OcppServerRepository ocppServerRepository = Mockito.mock(OcppServerRepository.class);
    private final ChargePointActivityService chargePointActivityService = Mockito.mock(ChargePointActivityService.class);
    private final ExtensionManagerBus bus = new ExtensionManagerBus();
    private final CXFNonSpringServlet servlet = new CXFNonSpringServlet();

    @BeforeEach
    public void startEndpoints() throws Exception {
        servlet.setBus(bus);
        servlet.init(new MockServletConfig());

        var chargePointService = Mockito.mock(ChargePointService.class);
        Mockito.when(chargePointService.getRegistration(argThat(CHARGE_BOX_ID::equalsIgnoreCase))).thenReturn(Optional.of(registration));
        Mockito.when(registration.chargeBoxId()).thenReturn(CHARGE_BOX_ID);
        Mockito.when(registration.registrationStatus()).thenReturn(RegistrationStatus.ACCEPTED);
        Mockito.when(registration.securityProfile()).thenReturn(OcppSecurityProfile.Profile_0);
        Mockito.when(service.statusNotification(any(), any())).thenReturn(new StatusNotificationResponse());
        Mockito.when(service.bootNotification(any(), any(), any())).thenReturn(
            new BootNotificationResponse()
                .withStatus(RegistrationStatus.ACCEPTED)
                .withCurrentTime(DateTime.now())
                .withInterval(60)
        );

        var config = new OcppConfiguration(bus, new MessageHeaderInterceptor(
            ocppServerRepository,
            chargePointService,
            chargePointActivityService,
            new ChargeBoxIdValidator(),
            Runnable::run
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
        var response = sendStatusNotification(version, VALID_STATUS);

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

    /**
     * We cannot authenticate a station over SOAP, so it must not be a way around the security profile.
     */
    @ParameterizedTest
    @EnumSource(value = OcppSecurityProfile.class, names = "Profile_0", mode = EnumSource.Mode.EXCLUDE)
    public void testStationWithSecurityProfile(OcppSecurityProfile profile) throws Exception {
        Mockito.when(registration.securityProfile()).thenReturn(profile);

        assertRejected(sendStatusNotification(OcppVersion.V_16, VALID_STATUS), "SecurityError");
        assertRejected(sendBootNotification("http://station.example/ocpp"), "SecurityError");
        Mockito.verifyNoInteractions(ocppServerRepository);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "http://station.example/ocpp", "https://192.168.1.5:8443/ocpp", "http://charge_box:8080", " http://station.example/ocpp "
    })
    public void testEndpointAddress(String address) throws Exception {
        assertBootProcessed(sendBootNotification(address));
        Mockito.verify(ocppServerRepository).updateEndpointAddress(CHARGE_BOX_ID, address.strip());
    }

    @ParameterizedTest
    @ValueSource(strings = {"file:///etc/passwd", "jms:queue:foo", "station.example", "http:foo", "http://", "http://a b"})
    public void testInvalidEndpointAddress(String address) throws Exception {
        assertBootProcessed(sendBootNotification(address));
        Mockito.verifyNoInteractions(ocppServerRepository);
    }

    /**
     * We can send requests to a Pending station as well, but its BootNotification is the only message with the address.
     */
    @Test
    public void testEndpointAddressOfPendingStation() throws Exception {
        Mockito.when(registration.registrationStatus()).thenReturn(RegistrationStatus.PENDING);

        assertRejected(sendStatusNotification(OcppVersion.V_16, VALID_STATUS), "SecurityError");
        assertBootProcessed(sendBootNotification("http://station.example/ocpp"));
        Mockito.verify(ocppServerRepository).updateEndpointAddress(CHARGE_BOX_ID, "http://station.example/ocpp");
    }

    @Test
    public void testEndpointAddressOfRejectedStation() throws Exception {
        Mockito.when(registration.registrationStatus()).thenReturn(RegistrationStatus.REJECTED);

        assertBootProcessed(sendBootNotification("http://station.example/ocpp"));
        Mockito.verifyNoInteractions(ocppServerRepository);
    }

    /**
     * The database is case-insensitive, but everything after it should see one and the same id for a station.
     */
    @ParameterizedTest
    @EnumSource(OcppVersion.class)
    public void testChargeBoxIdFromDatabaseIsUsed(OcppVersion version) throws Exception {
        var body = statusNotification(version, VALID_STATUS, "").replace(">" + CHARGE_BOX_ID + "<", ">cp<");

        Assertions.assertEquals(200, send(body).getStatus());
        Mockito.verify(service).statusNotification(any(), eq(CHARGE_BOX_ID));
        Mockito.verify(chargePointActivityService).ocppMessageReceived(CHARGE_BOX_ID);
    }

    /**
     * The router has to read until the body to find the OCPP version, even if this part did not arrive at once.
     */
    @ParameterizedTest
    @ValueSource(ints = {100, 10_000, 1_000_000})
    public void testHeaderArrivesInPieces(int headerSize) throws Exception {
        var response = send(statusNotification(OcppVersion.V_16, VALID_STATUS, "x".repeat(headerSize)));

        Assertions.assertEquals(200, response.getStatus(), response.getContentAsString());
        Mockito.verify(service).statusNotification(any(), eq(CHARGE_BOX_ID));
    }

    @Test
    public void testTooLargeHeader() throws Exception {
        send(statusNotification(OcppVersion.V_16, VALID_STATUS, "x".repeat(TOO_LARGE)));
        Mockito.verifyNoInteractions(service);
    }

    @Test
    public void testTooLargeBody() throws Exception {
        String info = "<info>" + "x".repeat(TOO_LARGE) + "</info>";
        var response = sendStatusNotification(OcppVersion.V_16, CONNECTOR_AND_ERROR + info + "<status>Available</status>");

        Assertions.assertEquals(500, response.getStatus());
        assertRejected(response, "Maximum");
    }

    private void assertBootProcessed(MockHttpServletResponse response) throws Exception {
        Assertions.assertEquals(200, response.getStatus(), response.getContentAsString());
        Mockito.verify(service).bootNotification(any(), eq(CHARGE_BOX_ID), any());
    }

    private void assertRejected(MockHttpServletResponse response, String expectedFault) throws Exception {
        var content = response.getContentAsString();
        Assertions.assertTrue(content.contains(expectedFault), content);
        Mockito.verifyNoInteractions(service);
    }

    private MockHttpServletResponse sendStatusNotification(OcppVersion version, String content) throws Exception {
        return send(statusNotification(version, content, ""));
    }

    private static String statusNotification(OcppVersion version, String content, String extraHeader) {
        String namespace = switch (version) {
            case V_12 -> "urn://Ocpp/Cs/2010/08/";
            case V_15 -> "urn://Ocpp/Cs/2012/06/";
            case V_16 -> "urn://Ocpp/Cs/2015/10/";
        };

        return """
            <s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope">
              <s:Header><extra xmlns="urn:extra">%4$s</extra><chargeBoxIdentity xmlns="%1$s">%2$s</chargeBoxIdentity></s:Header>
              <s:Body><statusNotificationRequest xmlns="%1$s">%3$s</statusNotificationRequest></s:Body>
            </s:Envelope>
            """.formatted(namespace, CHARGE_BOX_ID, content, extraHeader);
    }

    private MockHttpServletResponse sendBootNotification(String fromAddress) throws Exception {
        String body = """
            <s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope" xmlns:a="http://www.w3.org/2005/08/addressing">
              <s:Header>
                <chargeBoxIdentity xmlns="urn://Ocpp/Cs/2015/10/">%s</chargeBoxIdentity>
                <a:Action>/BootNotification</a:Action>
                <a:From><a:Address>%s</a:Address></a:From>
              </s:Header>
              <s:Body>
                <bootNotificationRequest xmlns="urn://Ocpp/Cs/2015/10/">
                  <chargePointVendor>vendor</chargePointVendor>
                  <chargePointModel>model</chargePointModel>
                </bootNotificationRequest>
              </s:Body>
            </s:Envelope>
            """.formatted(CHARGE_BOX_ID, fromAddress);

        return send(body);
    }

    private MockHttpServletResponse send(String body) throws Exception {
        var request = new MockHttpServletRequest("POST", SteveProperties.ROUTER_ENDPOINT_PATH) {
            @Override
            public ServletInputStream getInputStream() {
                return new SlowInputStream(getContentAsByteArray());
            }
        };
        request.setPathInfo(SteveProperties.ROUTER_ENDPOINT_PATH);
        request.setContentType("application/soap+xml; charset=utf-8");
        request.setContent(body.getBytes(StandardCharsets.UTF_8));

        var response = new MockHttpServletResponse();
        servlet.service(request, response);
        return response;
    }

    /**
     * Only a small part of the message is available at once, as it is the case with network packets.
     */
    private static class SlowInputStream extends DelegatingServletInputStream {
        private static final int PACKET_SIZE = 1_400;

        SlowInputStream(byte[] content) {
            super(new ByteArrayInputStream(content));
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            return super.read(b, off, Math.min(len, PACKET_SIZE));
        }

        @Override
        public int available() throws IOException {
            return Math.min(super.available(), PACKET_SIZE);
        }
    }
}
