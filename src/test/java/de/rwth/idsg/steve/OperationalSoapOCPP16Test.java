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
package de.rwth.idsg.steve;

import de.rwth.idsg.steve.config.SteveProperties;
import de.rwth.idsg.steve.ocpp.OcppProtocol;
import de.rwth.idsg.steve.ocpp.soap.MessageHeaderInterceptor;
import de.rwth.idsg.steve.repository.ReservationStatus;
import de.rwth.idsg.steve.repository.dto.ChargePoint;
import de.rwth.idsg.steve.repository.dto.ConnectorStatus;
import de.rwth.idsg.steve.repository.dto.Reservation;
import de.rwth.idsg.steve.repository.dto.Transaction;
import de.rwth.idsg.steve.service.CentralSystemService16_Service;
import de.rwth.idsg.steve.service.ChargePointActivityService;
import de.rwth.idsg.steve.service.ChargePointService;
import de.rwth.idsg.steve.service.dto.UnidentifiedIncomingObject;
import de.rwth.idsg.steve.utils.__DatabasePreparer__;
import jooq.steve.db.tables.records.TransactionRecord;
import lombok.extern.slf4j.Slf4j;
import ocpp.cs._2015._10.AuthorizationStatus;
import ocpp.cs._2015._10.AuthorizeRequest;
import ocpp.cs._2015._10.AuthorizeResponse;
import ocpp.cs._2015._10.BootNotificationRequest;
import ocpp.cs._2015._10.BootNotificationResponse;
import ocpp.cs._2015._10.CentralSystemService;
import ocpp.cs._2015._10.ChargePointErrorCode;
import ocpp.cs._2015._10.ChargePointStatus;
import ocpp.cs._2015._10.HeartbeatRequest;
import ocpp.cs._2015._10.HeartbeatResponse;
import ocpp.cs._2015._10.MeterValue;
import ocpp.cs._2015._10.MeterValuesRequest;
import ocpp.cs._2015._10.MeterValuesResponse;
import ocpp.cs._2015._10.RegistrationStatus;
import ocpp.cs._2015._10.SampledValue;
import ocpp.cs._2015._10.StartTransactionRequest;
import ocpp.cs._2015._10.StartTransactionResponse;
import ocpp.cs._2015._10.StatusNotificationRequest;
import ocpp.cs._2015._10.StatusNotificationResponse;
import ocpp.cs._2015._10.StopTransactionRequest;
import ocpp.cs._2015._10.StopTransactionResponse;
import org.apache.cxf.ws.addressing.AddressingProperties;
import org.apache.cxf.ws.addressing.EndpointReferenceUtils;
import org.apache.cxf.ws.addressing.JAXWSAConstants;
import org.awaitility.Awaitility;
import org.joda.time.DateTime;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.web.server.autoconfigure.ServerProperties;
import org.springframework.test.context.ActiveProfiles;

import jakarta.xml.ws.BindingProvider;
import jakarta.xml.ws.WebServiceException;

import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static de.rwth.idsg.steve.utils.Helpers.getForOcpp16;
import static de.rwth.idsg.steve.utils.Helpers.getPath;
import static de.rwth.idsg.steve.utils.Helpers.getRandomString;

/**
 * @author Andreas Heuvels <andreas.heuvels@rwth-aachen.de>
 * @since 22.03.18
 */
@Slf4j
@ActiveProfiles(profiles = "test")
@SpringBootTest(webEnvironment =  WebEnvironment.DEFINED_PORT)
public class OperationalSoapOCPP16Test {

    private static final String REGISTERED_CHARGE_BOX_ID = __DatabasePreparer__.getRegisteredChargeBoxId();
    private static final String REGISTERED_CHARGE_BOX_ID_2 = __DatabasePreparer__.getRegisteredChargeBoxId2();
    private static final String REGISTERED_OCPP_TAG = __DatabasePreparer__.getRegisteredOcppTag();
    private static final int numConnectors = 5;

    @Autowired
    private ServerProperties serverProperties;
    @Autowired
    private SteveProperties steveProperties;
    @Autowired
    private ChargePointService chargePointService;
    @Autowired
    private DSLContext dslContext;

    @Autowired
    private ChargePointActivityService chargePointActivityService;

    private __DatabasePreparer__ databasePreparer;
    private String path;

    @BeforeEach
    public void setup() {
        databasePreparer = new __DatabasePreparer__(dslContext);
        databasePreparer.prepare();
        path = getPath(serverProperties);
    }

    @AfterEach
    public void teardown() {
        steveProperties.getOcpp().setAutoRegisterUnknownStations(false);
        databasePreparer.cleanUp();
    }

    @Test
    public void testUnregisteredCP() {
        Assertions.assertFalse(steveProperties.getOcpp().isAutoRegisterUnknownStations());

        CentralSystemService client = getForOcpp16(path);
        String unknownChargeBoxId = getRandomString();

        BootNotificationResponse boot = client.bootNotification(
                new BootNotificationRequest()
                        .withChargePointVendor(getRandomString())
                        .withChargePointModel(getRandomString()),
                unknownChargeBoxId);

        Assertions.assertNotNull(boot);
        Assertions.assertNotEquals(RegistrationStatus.ACCEPTED, boot.getStatus());
        var activity = chargePointActivityService.getLatestActivity(List.of(unknownChargeBoxId));
        Assertions.assertNull(activity.get(unknownChargeBoxId));
    }

    /**
     * Reason: We started to check registration status by intercepting every SOAP message other than BootNotification
     * in {@link MessageHeaderInterceptor} and throw exception if station is not registered and auto-register is
     * disabled (and therefore early-exit the processing pipeline of the message).
     *
     * In case of BootNotification, the expected behaviour is to set RegistrationStatus.REJECTED in response, as done
     * by {@link CentralSystemService16_Service#bootNotification(BootNotificationRequest, String, OcppProtocol)}.
     * Therefore, no exception. This case is tested by {@link OperationalSoapOCPP16Test#testUnregisteredCP()} already.
     *
     * WS/JSON stations cannot connect at all if they are not registered, as ensured by {@link OcppWebSocketUpgrader}.
     */
    @Test
    public void testUnregisteredCPWithInterceptor() {
        Assertions.assertThrows(WebServiceException.class, () -> {
            Assertions.assertFalse(steveProperties.getOcpp().isAutoRegisterUnknownStations());

            CentralSystemService client = getForOcpp16(path);

            client.authorize(
                new AuthorizeRequest().withIdTag(REGISTERED_OCPP_TAG),
                getRandomString());
        });
    }

    /**
     * https://github.com/steve-community/steve/issues/2196
     */
    @Test
    public void testAutoRegisterWithBootNotification() {
        steveProperties.getOcpp().setAutoRegisterUnknownStations(true);

        var client = getForOcpp16(path);
        String chargeBoxId = getRandomString();
        String vendor = getRandomString();

        BootNotificationResponse boot = client.bootNotification(
                new BootNotificationRequest()
                        .withChargePointVendor(vendor)
                        .withChargePointModel(getRandomString()),
                chargeBoxId);

        Assertions.assertNotNull(boot);
        Assertions.assertEquals(RegistrationStatus.ACCEPTED, boot.getStatus());

        var details = databasePreparer.getCBDetails(chargeBoxId);
        Assertions.assertEquals(vendor, details.getChargeBox().getChargePointVendor());

        Assertions.assertNotNull(client.heartbeat(new HeartbeatRequest(), chargeBoxId));
    }

    /**
     * https://github.com/steve-community/steve/issues/2196
     */
    @Test
    public void testAutoRegisterWithoutBootNotification() {
        steveProperties.getOcpp().setAutoRegisterUnknownStations(true);

        var client = getForOcpp16(path);
        String chargeBoxId = getRandomString();

        Assertions.assertNotNull(client.heartbeat(new HeartbeatRequest(), chargeBoxId));
        Assertions.assertTrue(chargePointService.getChargeBoxIds().contains(chargeBoxId));
    }

    /**
     * The station must be in DB before the (async) endpoint address update, which happens for BootNotification as well.
     */
    @Test
    public void testAutoRegisterStoresEndpointAddressWithFirstBoot() {
        steveProperties.getOcpp().setAutoRegisterUnknownStations(true);

        String chargeBoxId = getRandomString();
        String endpointAddress = "http://localhost:12345/" + chargeBoxId;

        var client = getForOcpp16(path);

        AddressingProperties addressing = new AddressingProperties();
        addressing.setFrom(EndpointReferenceUtils.getEndpointReference(endpointAddress));
        ((BindingProvider) client).getRequestContext().put(JAXWSAConstants.CLIENT_ADDRESSING_PROPERTIES, addressing);

        BootNotificationResponse boot = client.bootNotification(
                new BootNotificationRequest()
                        .withChargePointVendor(getRandomString())
                        .withChargePointModel(getRandomString()),
                chargeBoxId);
        Assertions.assertEquals(RegistrationStatus.ACCEPTED, boot.getStatus());

        Awaitility.await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
            Assertions.assertEquals(
                endpointAddress,
                databasePreparer.getCBDetails(chargeBoxId).getChargeBox().getEndpointAddress()
            )
        );
    }

    @Test
    public void testInvalidChargeBoxIdIsNotAutoRegistered() {
        steveProperties.getOcpp().setAutoRegisterUnknownStations(true);

        var client = getForOcpp16(path);
        String withBoot = getRandomString() + "/<boot>";
        String withoutBoot = getRandomString() + "/<heartbeat>";

        Assertions.assertThrows(WebServiceException.class, () -> client.bootNotification(
                new BootNotificationRequest()
                        .withChargePointVendor(getRandomString())
                        .withChargePointModel(getRandomString()),
                withBoot));

        Assertions.assertThrows(WebServiceException.class, () -> client.heartbeat(new HeartbeatRequest(), withoutBoot));

        var registeredIds = chargePointService.getChargeBoxIds();
        Assertions.assertFalse(registeredIds.contains(withBoot));
        Assertions.assertFalse(registeredIds.contains(withoutBoot));

        Assertions.assertTrue(chargePointService.getUnknownChargePoints()
                                                .stream()
                                                .map(UnidentifiedIncomingObject::getKey)
                                                .noneMatch(it -> it.equals(withBoot) || it.equals(withoutBoot)));
    }

    /**
     * Same as WebSocket handshake: The id must be valid, even if the station is already in database.
     */
    @Test
    public void testInvalidChargeBoxIdIsRejectedEvenIfRegistered() {
        var client = getForOcpp16(path);
        String chargeBoxId = getRandomString() + "/1";
        chargePointService.addChargePointList(List.of(chargeBoxId));

        Assertions.assertThrows(WebServiceException.class, () -> client.heartbeat(new HeartbeatRequest(), chargeBoxId));
    }

    @Test
    public void testUnregisteredCPIsRemembered() {
        Assertions.assertFalse(steveProperties.getOcpp().isAutoRegisterUnknownStations());

        var client = getForOcpp16(path);
        String withBoot = getRandomString();
        String withoutBoot = getRandomString();

        client.bootNotification(
                new BootNotificationRequest()
                        .withChargePointVendor(getRandomString())
                        .withChargePointModel(getRandomString()),
                withBoot);

        Assertions.assertThrows(WebServiceException.class, () -> client.heartbeat(new HeartbeatRequest(), withoutBoot));

        Map<String, Integer> attempts = chargePointService.getUnknownChargePoints()
                                                          .stream()
                                                          .collect(Collectors.toMap(
                                                              UnidentifiedIncomingObject::getKey,
                                                              UnidentifiedIncomingObject::getNumberOfAttempts
                                                          ));
        Assertions.assertEquals(1, attempts.get(withBoot));
        Assertions.assertEquals(1, attempts.get(withoutBoot));

        var registeredIds = chargePointService.getChargeBoxIds();
        Assertions.assertFalse(registeredIds.contains(withBoot));
        Assertions.assertFalse(registeredIds.contains(withoutBoot));
    }

    @Test
    public void testRegisteredCP() {
        CentralSystemService client = getForOcpp16(path);
        DateTime before = DateTime.now();

        initStationWithBootNotification(client);

        ChargePoint.Details details = databasePreparer.getCBDetails(REGISTERED_CHARGE_BOX_ID);
        Assertions.assertTrue(details.getChargeBox().getOcppProtocol().contains("ocpp1.6"));

        DateTime lastHeartbeat = chargePointActivityService.getLatestActivity(List.of(REGISTERED_CHARGE_BOX_ID))
            .get(REGISTERED_CHARGE_BOX_ID);
        Assertions.assertFalse(lastHeartbeat.isBefore(before));
    }

    @Test
    public void testRegisteredIdTag() {
        CentralSystemService client = getForOcpp16(path);
        DateTime before = DateTime.now();

        AuthorizeResponse auth = client.authorize(
                new AuthorizeRequest().withIdTag(REGISTERED_OCPP_TAG),
                REGISTERED_CHARGE_BOX_ID);

        Assertions.assertNotNull(auth);
        Assertions.assertEquals(AuthorizationStatus.ACCEPTED, auth.getIdTagInfo().getStatus());
        DateTime lastHeartbeat = chargePointActivityService.getLatestActivity(List.of(REGISTERED_CHARGE_BOX_ID))
            .get(REGISTERED_CHARGE_BOX_ID);
        Assertions.assertFalse(lastHeartbeat.isBefore(before));
    }

    @Test
    public void testUnregisteredIdTag() {
        CentralSystemService client = getForOcpp16(path);

        AuthorizeResponse auth = client.authorize(
                new AuthorizeRequest().withIdTag(getRandomString()),
                REGISTERED_CHARGE_BOX_ID);

        Assertions.assertNotNull(auth);
        Assertions.assertEquals(AuthorizationStatus.INVALID, auth.getIdTagInfo().getStatus());
    }

    @Test
    public void testInTransactionStatusOfIdTag() {
        CentralSystemService client = getForOcpp16(path);

        StartTransactionResponse start = client.startTransaction(
                new StartTransactionRequest()
                        .withConnectorId(2)
                        .withIdTag(REGISTERED_OCPP_TAG)
                        .withTimestamp(nowWithoutMillis())
                        .withMeterStart(0),
                REGISTERED_CHARGE_BOX_ID
        );

        Assertions.assertNotNull(start);
        Assertions.assertTrue(start.getTransactionId() > 0);
        Assertions.assertTrue(databasePreparer.getOcppTagRecord(REGISTERED_OCPP_TAG).getInTransaction());

        StopTransactionResponse stop = client.stopTransaction(
                new StopTransactionRequest()
                        .withTransactionId(start.getTransactionId())
                        .withTimestamp(nowWithoutMillis())
                        .withIdTag(REGISTERED_OCPP_TAG)
                        .withMeterStop(30),
                REGISTERED_CHARGE_BOX_ID
        );

        Assertions.assertNotNull(stop);
        Assertions.assertFalse(databasePreparer.getOcppTagRecord(REGISTERED_OCPP_TAG).getInTransaction());
    }

    /**
     * https://github.com/steve-community/steve/issues/217
     * https://github.com/steve-community/steve/issues/219
     */
    @Test
    public void testAuthorizationStatus() {
        CentralSystemService client = getForOcpp16(path);

        {
            AuthorizeResponse auth1 = client.authorize(
                    new AuthorizeRequest().withIdTag(REGISTERED_OCPP_TAG),
                    REGISTERED_CHARGE_BOX_ID);
            Assertions.assertEquals(AuthorizationStatus.ACCEPTED, auth1.getIdTagInfo().getStatus());

            StartTransactionResponse start1 = client.startTransaction(
                    new StartTransactionRequest()
                            .withConnectorId(2)
                            .withIdTag(REGISTERED_OCPP_TAG)
                            .withTimestamp(nowWithoutMillis())
                            .withMeterStart(0),
                    REGISTERED_CHARGE_BOX_ID);
            Assertions.assertTrue(start1.getTransactionId() > 0);
            Assertions.assertEquals(AuthorizationStatus.ACCEPTED, start1.getIdTagInfo().getStatus());

            AuthorizeResponse auth1Retry = client.authorize(
                    new AuthorizeRequest().withIdTag(REGISTERED_OCPP_TAG),
                    REGISTERED_CHARGE_BOX_ID);
            Assertions.assertEquals(AuthorizationStatus.ACCEPTED, auth1Retry.getIdTagInfo().getStatus());
        }

        {
            AuthorizeResponse auth2 = client.authorize(
                    new AuthorizeRequest().withIdTag(REGISTERED_OCPP_TAG),
                    REGISTERED_CHARGE_BOX_ID_2);
            Assertions.assertEquals(AuthorizationStatus.ACCEPTED, auth2.getIdTagInfo().getStatus());

            StartTransactionResponse start2 = client.startTransaction(
                    new StartTransactionRequest()
                            .withConnectorId(2)
                            .withIdTag(REGISTERED_OCPP_TAG)
                            .withTimestamp(nowWithoutMillis())
                            .withMeterStart(0),
                    REGISTERED_CHARGE_BOX_ID_2);
            Assertions.assertTrue(start2.getTransactionId() > 0);
            Assertions.assertEquals(AuthorizationStatus.CONCURRENT_TX, start2.getIdTagInfo().getStatus());

            AuthorizeResponse auth2Retry = client.authorize(
                    new AuthorizeRequest().withIdTag(REGISTERED_OCPP_TAG),
                    REGISTERED_CHARGE_BOX_ID_2);
            Assertions.assertEquals(AuthorizationStatus.ACCEPTED, auth2Retry.getIdTagInfo().getStatus());
        }
    }

    @Test
    public void testStatusNotification() {
        CentralSystemService client = getForOcpp16(path);

        DateTime startingTime = DateTime.parse("2020-10-01T00:00:00.000Z");
        LinkedHashMap<DateTime, ChargePointStatus> timeStatusMap = new LinkedHashMap<>();
        for (int i = 0; i < ChargePointStatus.values().length; i++) {
            ChargePointStatus status = ChargePointStatus.values()[i];
            timeStatusMap.put(startingTime.plusMinutes(i), status);
        }

        // -------------------------------------------------------------------------
        // init the station and verify db connector status values
        // -------------------------------------------------------------------------

        initStationWithBootNotification(client);

        // test all status enum values
        for (var entry : timeStatusMap.entrySet()) {
            // status for numConnectors connectors + connector 0 (main controller of CP)
            for (int i = 0; i <= numConnectors; i++) {
                StatusNotificationResponse status = client.statusNotification(
                        new StatusNotificationRequest()
                                .withErrorCode(ChargePointErrorCode.NO_ERROR)
                                .withStatus(entry.getValue())
                                .withConnectorId(i)
                                .withTimestamp(entry.getKey()),
                        REGISTERED_CHARGE_BOX_ID
                );
                Assertions.assertNotNull(status);
            }

            List<ConnectorStatus> connectorStatusList = databasePreparer.getChargePointConnectorStatus();
            for (ConnectorStatus connectorStatus : connectorStatusList) {
                Assertions.assertEquals(entry.getValue().value(), connectorStatus.getStatus());
                Assertions.assertEquals(ChargePointErrorCode.NO_ERROR.value(), connectorStatus.getErrorCode());
            }
        }

        // -------------------------------------------------------------------------
        // send status for faulty connector and verify db values
        // -------------------------------------------------------------------------

        int faultyConnectorId = 1;
        DateTime faultedTime = timeStatusMap.lastEntry().getKey().plusMinutes(1);

        StatusNotificationResponse statusConnectorError = client.statusNotification(
                new StatusNotificationRequest()
                        .withErrorCode(ChargePointErrorCode.HIGH_TEMPERATURE)
                        .withStatus(ChargePointStatus.FAULTED)
                        .withConnectorId(faultyConnectorId)
                        .withTimestamp(faultedTime),
                REGISTERED_CHARGE_BOX_ID
        );
        Assertions.assertNotNull(statusConnectorError);

        List<ConnectorStatus> connectorStatusList = databasePreparer.getChargePointConnectorStatus();
        for (ConnectorStatus connectorStatus : connectorStatusList) {
            if (connectorStatus.getConnectorId() == faultyConnectorId) {
                Assertions.assertEquals(ChargePointStatus.FAULTED.value(), connectorStatus.getStatus());
                Assertions.assertEquals(ChargePointErrorCode.HIGH_TEMPERATURE.value(), connectorStatus.getErrorCode());
            } else {
                Assertions.assertNotEquals(ChargePointStatus.FAULTED.value(), connectorStatus.getStatus());
                Assertions.assertNotEquals(ChargePointErrorCode.HIGH_TEMPERATURE.value(), connectorStatus.getErrorCode());
            }
        }
    }

    @Test
    public void testReservation() {
        int usedConnectorID = 1;

        CentralSystemService client = getForOcpp16(path);
        DateTime baseTime = nowWithoutMillis();

        // -------------------------------------------------------------------------
        // init the station and make reservation
        // -------------------------------------------------------------------------

        initStationWithBootNotification(client);
        initConnectorsWithStatusNotification(client);

        int reservationId = databasePreparer.makeReservation(usedConnectorID);

        // -------------------------------------------------------------------------
        // startTransaction (invalid reservationId)
        // -------------------------------------------------------------------------

        int nonExistingReservationId = reservationId + 17;

        StartTransactionResponse startInvalid = client.startTransaction(
                new StartTransactionRequest()
                        .withConnectorId(usedConnectorID)
                        .withIdTag(REGISTERED_OCPP_TAG)
                        .withTimestamp(baseTime.plusSeconds(1))
                        .withMeterStart(0)
                        .withReservationId(nonExistingReservationId),
                REGISTERED_CHARGE_BOX_ID
        );
        Assertions.assertNotNull(startInvalid);

        // validate that the transaction is written to db, even though reservation was invalid
        List<Transaction> transactions = databasePreparer.getTransactions();
        Assertions.assertEquals(1, transactions.size());
        Assertions.assertEquals(startInvalid.getTransactionId(), transactions.get(0).getId());

        // make sure that this invalid reservation had no side effects
        {
            List<Reservation> reservations = databasePreparer.getReservations();
            Assertions.assertEquals(1, reservations.size());
            Reservation res = reservations.get(0);
            Assertions.assertEquals(reservationId, res.getId());
            Assertions.assertEquals(ReservationStatus.ACCEPTED.value(), res.getStatus());
        }

        // -------------------------------------------------------------------------
        // startTransaction (idtag and connectorid are not the ones from the reservation)
        // -------------------------------------------------------------------------

        StartTransactionResponse startWrongTag = client.startTransaction(
                new StartTransactionRequest()
                        .withConnectorId(3)
                        .withIdTag(getRandomString())
                        .withTimestamp(baseTime.plusSeconds(2))
                        .withMeterStart(0)
                        .withReservationId(reservationId),
                REGISTERED_CHARGE_BOX_ID
        );
        Assertions.assertNotNull(startWrongTag);

        {
            List<Reservation> reservations = databasePreparer.getReservations();
            Assertions.assertEquals(1, reservations.size());
            Reservation res = reservations.get(0);
            Assertions.assertEquals(ReservationStatus.ACCEPTED.value(), res.getStatus());
            Assertions.assertNull(res.getTransactionId());
        }

        // -------------------------------------------------------------------------
        // startTransaction (valid)
        // -------------------------------------------------------------------------

        StartTransactionResponse startValidId = client.startTransaction(
                new StartTransactionRequest()
                        .withConnectorId(usedConnectorID)
                        .withIdTag(REGISTERED_OCPP_TAG)
                        .withTimestamp(baseTime.plusSeconds(3))
                        .withMeterStart(0)
                        .withReservationId(reservationId),
                REGISTERED_CHARGE_BOX_ID
        );
        Assertions.assertNotNull(startValidId);
        Integer transactionIdValid = startValidId.getTransactionId();

        {
            List<Reservation> reservations = databasePreparer.getReservations();
            Assertions.assertEquals(reservations.size(), 1);
            Reservation res = reservations.get(0);
            Assertions.assertEquals(ReservationStatus.USED.value(), res.getStatus());
            Assertions.assertEquals(transactionIdValid, res.getTransactionId());
        }

        // -------------------------------------------------------------------------
        // startTransaction (valid again)
        // -------------------------------------------------------------------------

        StartTransactionResponse startValidIdUsedTwice = client.startTransaction(
                new StartTransactionRequest()
                        .withConnectorId(usedConnectorID)
                        .withIdTag(REGISTERED_OCPP_TAG)
                        .withTimestamp(baseTime.plusSeconds(4))
                        .withMeterStart(0)
                        .withReservationId(reservationId),
                REGISTERED_CHARGE_BOX_ID
        );
        Assertions.assertNotNull(startValidIdUsedTwice);

        {
            List<Reservation> reservations = databasePreparer.getReservations();
            Assertions.assertEquals(reservations.size(), 1);
            Reservation res = reservations.get(0);
            Assertions.assertEquals(ReservationStatus.USED.value(), res.getStatus());
            Assertions.assertEquals(transactionIdValid, res.getTransactionId());
        }
    }

    @Test
    public void testWithMeterValuesAndTransactionData() {
        testBody(getMeterValues(), getTransactionData());
    }

    @Test
    public void testWithMeterValues() {
        testBody(getMeterValues(), null);
    }

    @Test
    public void testWithTransactionData() {
        testBody(null, getTransactionData());
    }

    @Test
    public void testWithoutMeterValuesAndTransactionData() {
        testBody(null, null);
    }

    private void testBody(List<MeterValue> meterValues, List<MeterValue> transactionData) {
        final int usedConnectorID = 1;

        CentralSystemService client = getForOcpp16(path);

        initStationWithBootNotification(client);
        initConnectorsWithStatusNotification(client);

        // heartbeat
        HeartbeatResponse heartbeat = client.heartbeat(
                new HeartbeatRequest(),
                REGISTERED_CHARGE_BOX_ID
        );
        Assertions.assertNotNull(heartbeat);

        // Auth
        AuthorizeResponse auth = client.authorize(
                new AuthorizeRequest().withIdTag(REGISTERED_OCPP_TAG),
                REGISTERED_CHARGE_BOX_ID
        );
        // Simple request, not much done here
        Assertions.assertNotNull(auth);
        Assertions.assertEquals(AuthorizationStatus.ACCEPTED, auth.getIdTagInfo().getStatus());


        // startTransaction
        DateTime startTimeStamp = nowWithoutMillis();
        StartTransactionResponse start = client.startTransaction(
                new StartTransactionRequest()
                        .withConnectorId(usedConnectorID)
                        .withIdTag(REGISTERED_OCPP_TAG)
                        .withTimestamp(startTimeStamp)
                        .withMeterStart(0),
                REGISTERED_CHARGE_BOX_ID
        );
        Assertions.assertNotNull(start);

        int transactionID = start.getTransactionId();

        List<TransactionRecord> allTransactions = databasePreparer.getTransactionRecords();
        Assertions.assertEquals(1, allTransactions.size());

        {
            TransactionRecord t = allTransactions.get(0);
            Assertions.assertEquals(startTimeStamp, t.getStartTimestamp());
            Assertions.assertEquals(0, Integer.parseInt(t.getStartValue()));

            Assertions.assertNull(t.getStopTimestamp());
            Assertions.assertNull(t.getStopReason());
            Assertions.assertNull(t.getStopValue());
        }

        // status
        StatusNotificationResponse statusStart = client.statusNotification(
                new StatusNotificationRequest()
                        .withStatus(ChargePointStatus.CHARGING)
                        .withErrorCode(ChargePointErrorCode.NO_ERROR)
                        .withConnectorId(0)
                        .withTimestamp(nowWithoutMillis()),
                REGISTERED_CHARGE_BOX_ID

        );
        Assertions.assertNotNull(statusStart);

        // send meterValues
        if (meterValues != null) {
            MeterValuesResponse meter = client.meterValues(
                    new MeterValuesRequest()
                            .withConnectorId(usedConnectorID)
                            .withTransactionId(transactionID)
                            .withMeterValue(meterValues),
                    REGISTERED_CHARGE_BOX_ID
            );
            Assertions.assertNotNull(meter);
            checkMeterValues(meterValues, transactionID);
        }

        // stopTransaction
        DateTime stopTimeStamp = nowWithoutMillis();
        int stopValue = 30;
        StopTransactionResponse stop = client.stopTransaction(
                new StopTransactionRequest()
                        .withTransactionId(transactionID)
                        .withTransactionData(transactionData)
                        .withTimestamp(stopTimeStamp)
                        .withIdTag(REGISTERED_OCPP_TAG)
                        .withMeterStop(stopValue),
                REGISTERED_CHARGE_BOX_ID
        );

        {
            Assertions.assertNotNull(stop);
            List<TransactionRecord> transactionsStop = databasePreparer.getTransactionRecords();
            Assertions.assertEquals(1, transactionsStop.size());
            TransactionRecord t = transactionsStop.get(0);
            Assertions.assertEquals(stopTimeStamp, t.getStopTimestamp());
            Assertions.assertEquals(stopValue, Integer.parseInt(t.getStopValue()));

            if (transactionData != null) {
                checkMeterValues(transactionData, transactionID);
            }
        }

        // status
        StatusNotificationResponse statusStop = client.statusNotification(
                new StatusNotificationRequest()
                        .withStatus(ChargePointStatus.AVAILABLE)
                        .withErrorCode(ChargePointErrorCode.NO_ERROR)
                        .withConnectorId(usedConnectorID)
                        .withTimestamp(nowWithoutMillis()),
                REGISTERED_CHARGE_BOX_ID
        );
        Assertions.assertNotNull(statusStop);
    }

    private void initStationWithBootNotification(CentralSystemService client) {
        BootNotificationResponse boot = client.bootNotification(
                new BootNotificationRequest()
                        .withChargePointVendor(getRandomString())
                        .withChargePointModel(getRandomString()),
                REGISTERED_CHARGE_BOX_ID);
        Assertions.assertNotNull(boot);
        Assertions.assertEquals(RegistrationStatus.ACCEPTED, boot.getStatus());
    }

    private void initConnectorsWithStatusNotification(CentralSystemService client) {
        for (int i = 0; i <= numConnectors; i++) {
            StatusNotificationResponse statusBoot = client.statusNotification(
                    new StatusNotificationRequest()
                            .withErrorCode(ChargePointErrorCode.NO_ERROR)
                            .withStatus(ChargePointStatus.AVAILABLE)
                            .withConnectorId(i)
                            .withTimestamp(nowWithoutMillis()),
                    REGISTERED_CHARGE_BOX_ID
            );
            Assertions.assertNotNull(statusBoot);
        }
    }

    private void checkMeterValues(List<MeterValue> meterValues, int transactionPk) {
        var context = databasePreparer.getContext(transactionPk);

        // iterate over all created meter values
        for (MeterValue meterValue : meterValues) {
            List<SampledValue> sampledValues = meterValue.getSampledValue();
            Assertions.assertFalse(sampledValues.isEmpty());
            boolean thisValueFound = false;
            // and check, if it can be found in the DB
            for (var values : context.values()) {
                if (values.getValue().equals(sampledValues.get(0).getValue())) {
                    thisValueFound = true;
                    break;
                }
            }
            Assertions.assertTrue(thisValueFound);
        }
    }

    private List<MeterValue> getTransactionData() {
        return Arrays.asList(
                createMeterValue("0.0"),
                createMeterValue("10.0"),
                createMeterValue("20.0"),
                createMeterValue("30.0")
        );
    }

    private List<MeterValue> getMeterValues() {
        return Arrays.asList(
                createMeterValue("3.0"),
                createMeterValue("13.0"),
                createMeterValue("23.0")
        );
    }

    private static MeterValue createMeterValue(String val) {
        return new MeterValue().withTimestamp(nowWithoutMillis())
                               .withSampledValue(new SampledValue().withValue(val));
    }

    /**
     * https://github.com/steve-community/steve/issues/1371
     */
    private static DateTime nowWithoutMillis() {
        return DateTime.now().withMillisOfSecond(0);
    }
}
