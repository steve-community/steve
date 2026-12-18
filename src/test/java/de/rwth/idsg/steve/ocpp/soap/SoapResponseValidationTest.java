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

import com.sun.net.httpserver.HttpServer;
import de.rwth.idsg.steve.ocpp.OcppProtocol;
import de.rwth.idsg.steve.ocpp.RequestResult;
import de.rwth.idsg.steve.ocpp.task.ResetTask;
import de.rwth.idsg.steve.repository.dto.ChargePointSelect;
import de.rwth.idsg.steve.web.dto.ocpp.ResetParams;
import ocpp.cp._2015._10.ResetType;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.web.server.autoconfigure.ServerProperties;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

/**
 * Sends requests to a minimal SOAP station to check how its responses are processed.
 */
public class SoapResponseValidationTest {

    private static final String CHARGE_BOX_ID = "CP";

    private final ChargePointServiceSoapInvoker invoker =
        new ChargePointServiceSoapInvoker(new ClientProvider(new ServerProperties()));

    private HttpServer station;
    private volatile String responseBody;

    @BeforeEach
    public void startStation() throws Exception {
        station = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        station.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/soap+xml; charset=utf-8");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        station.start();
    }

    @AfterEach
    public void stopStation() {
        station.stop(0);
    }

    @ParameterizedTest
    @EnumSource(names = {"V_12_SOAP", "V_15_SOAP", "V_16_SOAP"})
    public void testValidStatus(OcppProtocol protocol) {
        var result = reset(protocol, "<status>Accepted</status>");

        Assertions.assertEquals("Accepted", result.getResponse());
        Assertions.assertNull(result.getErrorMessage());
    }

    @ParameterizedTest
    @EnumSource(names = {"V_12_SOAP", "V_15_SOAP", "V_16_SOAP"})
    public void testMissingStatus(OcppProtocol protocol) {
        assertInvalidStatus(reset(protocol, ""));
    }

    @ParameterizedTest
    @EnumSource(names = {"V_12_SOAP", "V_15_SOAP", "V_16_SOAP"})
    public void testUnknownStatus(OcppProtocol protocol) {
        assertInvalidStatus(reset(protocol, "<status>Foo</status>"));
    }

    private static void assertInvalidStatus(RequestResult result) {
        Assertions.assertNull(result.getResponse());
        Assertions.assertTrue(result.getErrorMessage().contains("status: "), result.getErrorMessage());
    }

    private RequestResult reset(OcppProtocol protocol, String content) {
        String namespace = switch (protocol.getVersion()) {
            case V_12 -> "urn://Ocpp/Cp/2010/08/";
            case V_15 -> "urn://Ocpp/Cp/2012/06/";
            case V_16 -> "urn://Ocpp/Cp/2015/10/";
        };

        responseBody = """
            <s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope">
              <s:Body><resetResponse xmlns="%s">%s</resetResponse></s:Body>
            </s:Envelope>
            """.formatted(namespace, content);

        var address = "http://%s:%d/".formatted(station.getAddress().getHostString(), station.getAddress().getPort());
        var cps = new ChargePointSelect(protocol, CHARGE_BOX_ID, address);

        var params = new ResetParams();
        params.setResetType(ResetType.SOFT);
        params.setChargeBoxIdList(List.of(CHARGE_BOX_ID));

        var task = new ResetTask(params);
        invoker.reset(cps, task);

        Awaitility.await().atMost(Duration.ofSeconds(10)).until(task::isFinished);
        return task.getResultMap().get(CHARGE_BOX_ID);
    }
}
