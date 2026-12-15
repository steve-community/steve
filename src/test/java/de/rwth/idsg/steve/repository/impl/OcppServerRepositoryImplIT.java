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
package de.rwth.idsg.steve.repository.impl;

import de.rwth.idsg.steve.ocpp.OcppProtocol;
import de.rwth.idsg.steve.repository.OcppServerRepository;
import de.rwth.idsg.steve.repository.dto.ChargeBoxActivity;
import de.rwth.idsg.steve.repository.dto.InsertConnectorStatusParams;
import de.rwth.idsg.steve.repository.dto.InsertTransactionParams;
import de.rwth.idsg.steve.repository.dto.UpdateChargeboxParams;
import de.rwth.idsg.steve.repository.dto.UpdateTransactionParams;
import jooq.steve.db.enums.EvseTopologySource;
import jooq.steve.db.enums.TransactionStopEventActor;
import jooq.steve.db.tables.records.ReservationRecord;
import jooq.steve.db.tables.records.TransactionRecord;
import ocpp.cs._2015._10.MeterValue;
import org.joda.time.DateTime;
import org.jooq.DSLContext;
import org.jooq.Record2;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;

import static jooq.steve.db.tables.ChargeBox.CHARGE_BOX;
import static jooq.steve.db.tables.ConnectorStatus.CONNECTOR_STATUS;
import static jooq.steve.db.tables.Evse.EVSE;
import static jooq.steve.db.tables.EvseConnector.EVSE_CONNECTOR;
import static jooq.steve.db.tables.Reservation.RESERVATION;
import static jooq.steve.db.tables.TransactionStart.TRANSACTION_START;
import static jooq.steve.db.tables.TransactionStop.TRANSACTION_STOP;
import static jooq.steve.db.tables.TransactionStopFailed.TRANSACTION_STOP_FAILED;

/**
 * Created with assistance from GPT-5.3-Codex
 */
public class OcppServerRepositoryImplIT extends AbstractRepositoryITBase {

    @Autowired
    private DSLContext dslContext;
    @Autowired
    private OcppServerRepository repository;

    @BeforeEach
    public void setup() {
        resetDatabase(dslContext);
    }

    @Test
    public void updateChargebox() {
        assertNoDatabaseException(() -> repository.updateChargebox(updateChargeboxParams()));
        String vendor = dslContext.select(CHARGE_BOX.CHARGE_POINT_VENDOR)
            .from(CHARGE_BOX)
            .where(CHARGE_BOX.CHARGE_BOX_ID.eq(KNOWN_CHARGE_BOX_ID))
            .fetchOne(CHARGE_BOX.CHARGE_POINT_VENDOR);
        Assertions.assertEquals("vendor", vendor);
    }

    @Test
    public void updateOcppProtocol() {
        assertNoDatabaseException(() -> repository.updateOcppProtocol(KNOWN_CHARGE_BOX_ID, OcppProtocol.V_16_JSON));
        String protocol = dslContext.select(CHARGE_BOX.OCPP_PROTOCOL)
            .from(CHARGE_BOX)
            .where(CHARGE_BOX.CHARGE_BOX_ID.eq(KNOWN_CHARGE_BOX_ID))
            .fetchOne(CHARGE_BOX.OCPP_PROTOCOL);
        Assertions.assertEquals(OcppProtocol.V_16_JSON.getCompositeValue(), protocol);
    }

    @Test
    public void updateEndpointAddress() {
        assertNoDatabaseException(() -> repository.updateEndpointAddress(KNOWN_CHARGE_BOX_ID, "ws://example"));
        String endpoint = dslContext.select(CHARGE_BOX.ENDPOINT_ADDRESS)
            .from(CHARGE_BOX)
            .where(CHARGE_BOX.CHARGE_BOX_ID.eq(KNOWN_CHARGE_BOX_ID))
            .fetchOne(CHARGE_BOX.ENDPOINT_ADDRESS);
        Assertions.assertEquals("ws://example", endpoint);
    }

    @Test
    public void updateChargeboxFirmwareStatus() {
        assertNoDatabaseException(() -> repository.updateChargeboxFirmwareStatus(KNOWN_CHARGE_BOX_ID, "Downloading"));
        String status = dslContext.select(CHARGE_BOX.FW_UPDATE_STATUS)
            .from(CHARGE_BOX)
            .where(CHARGE_BOX.CHARGE_BOX_ID.eq(KNOWN_CHARGE_BOX_ID))
            .fetchOne(CHARGE_BOX.FW_UPDATE_STATUS);
        Assertions.assertEquals("Downloading", status);
    }

    @Test
    public void updateChargeboxDiagnosticsStatus() {
        assertNoDatabaseException(() -> repository.updateChargeboxDiagnosticsStatus(KNOWN_CHARGE_BOX_ID, "Idle"));
        String status = dslContext.select(CHARGE_BOX.DIAGNOSTICS_STATUS)
            .from(CHARGE_BOX)
            .where(CHARGE_BOX.CHARGE_BOX_ID.eq(KNOWN_CHARGE_BOX_ID))
            .fetchOne(CHARGE_BOX.DIAGNOSTICS_STATUS);
        Assertions.assertEquals("Idle", status);
    }

    @Test
    public void updateChargeboxActivity() {
        DateTime ocppMessage = DateTime.now().withMillisOfSecond(123);
        DateTime pong = ocppMessage.plusMillis(1);
        assertNoDatabaseException(() -> repository.updateChargeboxActivity(
            Map.of(KNOWN_CHARGE_BOX_ID, new ChargeBoxActivity(ocppMessage, pong))
        ));

        var stored = fetchActivity(KNOWN_CHARGE_BOX_ID);
        assertSameInstant(ocppMessage, stored.value1());
        assertSameInstant(pong, stored.value2());
    }

    @Test
    public void updateChargebox_neverMovesTheLastOcppMessageBackwards() {
        DateTime ts = DateTime.now().withMillisOfSecond(0);
        repository.updateChargeboxActivity(Map.of(KNOWN_CHARGE_BOX_ID, new ChargeBoxActivity(ts, null)));

        repository.updateChargebox(UpdateChargeboxParams.builder()
            .chargeBoxId(KNOWN_CHARGE_BOX_ID)
            .ocppProtocol(OcppProtocol.V_16_JSON)
            .lastOcppMessageTimestamp(ts.minusMinutes(1))
            .build());

        assertSameInstant(ts, fetchActivity(KNOWN_CHARGE_BOX_ID).value1());
    }

    @Test
    public void updateChargeboxActivity_updatesOnlyTheGivenStations() {
        String otherChargeBoxId = KNOWN_CHARGE_BOX_ID + "_other";
        String untouchedChargeBoxId = KNOWN_CHARGE_BOX_ID + "_untouched";
        for (String id : List.of(otherChargeBoxId, untouchedChargeBoxId)) {
            dslContext.insertInto(CHARGE_BOX).set(CHARGE_BOX.CHARGE_BOX_ID, id).execute();
        }
        DateTime ts = DateTime.now().withMillisOfSecond(0);

        repository.updateChargeboxActivity(Map.of(
            KNOWN_CHARGE_BOX_ID, new ChargeBoxActivity(ts, null),
            otherChargeBoxId, new ChargeBoxActivity(null, ts)
        ));

        assertSameInstant(ts, fetchActivity(KNOWN_CHARGE_BOX_ID).value1());
        assertSameInstant(ts, fetchActivity(otherChargeBoxId).value2());
        Assertions.assertNull(fetchActivity(untouchedChargeBoxId).value1());
        Assertions.assertNull(fetchActivity(untouchedChargeBoxId).value2());
    }

    @Test
    public void getChargeboxActivity() {
        DateTime ts = DateTime.now().withMillisOfSecond(0);
        repository.updateChargeboxActivity(Map.of(KNOWN_CHARGE_BOX_ID, new ChargeBoxActivity(ts, null)));

        var activity = repository.getChargeboxActivity(List.of(KNOWN_CHARGE_BOX_ID, "unknown"));

        Assertions.assertEquals(1, activity.size());
        Assertions.assertEquals(ts.getMillis(), activity.get(KNOWN_CHARGE_BOX_ID).lastOcppMessage().getMillis());
        Assertions.assertNull(activity.get(KNOWN_CHARGE_BOX_ID).lastPong());
    }

    @Test
    public void updateChargeboxActivity_leavesNullTimestampsUntouched() {
        DateTime ts = DateTime.now().withMillisOfSecond(0);
        repository.updateChargeboxActivity(Map.of(KNOWN_CHARGE_BOX_ID, new ChargeBoxActivity(ts, ts)));

        repository.updateChargeboxActivity(Map.of(KNOWN_CHARGE_BOX_ID, new ChargeBoxActivity(null, ts.plusMinutes(1))));

        var stored = fetchActivity(KNOWN_CHARGE_BOX_ID);
        assertSameInstant(ts, stored.value1());
        assertSameInstant(ts.plusMinutes(1), stored.value2());
    }

    @Test
    public void updateChargeboxActivity_neverMovesTimestampsBackwards() {
        DateTime ts = DateTime.now().withMillisOfSecond(0);
        repository.updateChargeboxActivity(Map.of(KNOWN_CHARGE_BOX_ID, new ChargeBoxActivity(ts, ts)));

        repository.updateChargeboxActivity(
            Map.of(KNOWN_CHARGE_BOX_ID, new ChargeBoxActivity(ts.minusMinutes(1), ts.minusMinutes(1)))
        );

        var stored = fetchActivity(KNOWN_CHARGE_BOX_ID);
        assertSameInstant(ts, stored.value1());
        assertSameInstant(ts, stored.value2());
    }

    @Test
    public void insertConnectorStatus() {
        assertNoDatabaseException(() -> repository.insertConnectorStatus(connectorStatusParams()));
        Integer count = dslContext.selectCount()
            .from(CONNECTOR_STATUS)
            .fetchOne(0, int.class);
        Assertions.assertEquals(1, count);
    }

    @Test
    public void insertConnectorStatusCreatesOcpp1PhysicalConnector() {
        int ocpp1ConnectorId = 2;
        assertNoDatabaseException(() -> repository.insertConnectorStatus(
            connectorStatusParams(ocpp1ConnectorId)
        ));

        Integer physicalConnectorId = dslContext.select(EVSE_CONNECTOR.CONNECTOR_ID)
            .from(EVSE_CONNECTOR)
            .join(EVSE).on(EVSE.EVSE_PK.eq(EVSE_CONNECTOR.EVSE_PK))
            .where(EVSE.CHARGE_BOX_ID.eq(KNOWN_CHARGE_BOX_ID))
            .and(EVSE.TOPOLOGY_SOURCE.eq(EvseTopologySource.ocpp1))
            .and(EVSE.EVSE_ID.eq(ocpp1ConnectorId))
            .fetchOne(EVSE_CONNECTOR.CONNECTOR_ID);

        Assertions.assertEquals(1, physicalConnectorId);
    }

    @Test
    public void insertMeterValuesByConnectorAndTransactionId() {
        assertNoDatabaseException(() -> repository.insertMeterValues(KNOWN_CHARGE_BOX_ID, List.of(new MeterValue()), 1, 1));
    }

    @Test
    public void insertMeterValuesByTransactionRecord() {
        TransactionRecord transaction = new TransactionRecord();
        transaction.setEvsePk(1);
        transaction.setTransactionPk(1);
        assertNoDatabaseException(() -> repository.insertMeterValues(KNOWN_CHARGE_BOX_ID, List.of(new MeterValue()), transaction));
    }

    @Test
    public void getTransaction() {
        var params = insertTransactionParams();
        int txId = repository.insertTransaction(params);
        var tx = assertNoDatabaseException(() -> repository.getTransaction(KNOWN_CHARGE_BOX_ID, params.getConnectorId(), txId));
        Assertions.assertNotNull(tx);
        Assertions.assertEquals(txId, tx.getTransactionPk());
    }

    @Test
    public void insertTransaction() {
        Integer txId = assertNoDatabaseException(() -> repository.insertTransaction(insertTransactionParams()));
        Assertions.assertNotNull(txId);

        Integer count = dslContext.selectCount()
            .from(TRANSACTION_START)
            .where(TRANSACTION_START.TRANSACTION_PK.eq(txId))
            .fetchOne(0, int.class);
        Assertions.assertEquals(1, count);
    }

    @Test
    public void insertTransaction_usesChargePointWideReservation() {
        Integer connectorPkZero = dslContext.insertInto(EVSE)
            .set(EVSE.CHARGE_BOX_ID, KNOWN_CHARGE_BOX_ID)
            .set(EVSE.TOPOLOGY_SOURCE, EvseTopologySource.ocpp1)
            .set(EVSE.EVSE_ID, 0)
            .returning(EVSE.EVSE_PK)
            .fetchOne()
            .getEvsePk();
        Assertions.assertNotNull(connectorPkZero);

        Integer reservationId = dslContext.insertInto(RESERVATION)
            .set(RESERVATION.EVSE_PK, connectorPkZero)
            .set(RESERVATION.ID_TAG, KNOWN_OCPP_TAG)
            .set(RESERVATION.START_DATETIME, DateTime.now())
            .set(RESERVATION.EXPIRY_DATETIME, DateTime.now().plusHours(1))
            .set(RESERVATION.STATUS, "ACCEPTED")
            .returning(RESERVATION.RESERVATION_PK)
            .fetchOne()
            .getReservationPk();
        Assertions.assertNotNull(reservationId);

        InsertTransactionParams params = InsertTransactionParams.builder()
            .chargeBoxId(KNOWN_CHARGE_BOX_ID)
            .connectorId(1)
            .idTag(KNOWN_OCPP_TAG)
            .reservationId(reservationId)
            .startTimestamp(DateTime.now())
            .startMeterValue("1000")
            .eventTimestamp(DateTime.now())
            .build();

        Integer txId = assertNoDatabaseException(() -> repository.insertTransaction(params));
        Assertions.assertNotNull(txId);

        ReservationRecord reservation = dslContext.selectFrom(RESERVATION)
            .where(RESERVATION.RESERVATION_PK.eq(reservationId))
            .fetchOne();
        Assertions.assertNotNull(reservation);
        Assertions.assertEquals("USED", reservation.getStatus());
        Assertions.assertEquals(txId, reservation.getTransactionPk());
    }

    @Test
    public void updateTransaction() {
        int txId = repository.insertTransaction(insertTransactionParams());
        assertNoDatabaseException(() -> repository.updateTransaction(updateTransactionParams(txId)));

        Integer count = dslContext.selectCount()
            .from(TRANSACTION_STOP)
            .where(TRANSACTION_STOP.TRANSACTION_PK.eq(txId))
            .fetchOne(0, int.class);
        Assertions.assertEquals(1, count);
    }

    @Test
    public void updateTransactionAsFailed() {
        int txId = repository.insertTransaction(insertTransactionParams());
        assertNoDatabaseException(() -> repository.updateTransactionAsFailed(
            updateTransactionParams(txId),
            List.of("first reason", "second reason")
        ));

        String failReason = dslContext.select(TRANSACTION_STOP_FAILED.FAIL_REASON)
            .from(TRANSACTION_STOP_FAILED)
            .where(TRANSACTION_STOP_FAILED.TRANSACTION_PK.eq(txId))
            .fetchOne(TRANSACTION_STOP_FAILED.FAIL_REASON);
        Assertions.assertEquals("first reason,second reason", failReason);
    }

    private void seedTransactionStart(int transactionId) {
        Integer connectorPk = dslContext.select(EVSE.EVSE_PK)
            .from(EVSE)
            .where(EVSE.CHARGE_BOX_ID.eq(KNOWN_CHARGE_BOX_ID))
            .and(EVSE.TOPOLOGY_SOURCE.eq(EvseTopologySource.ocpp1))
            .and(EVSE.EVSE_ID.eq(1))
            .fetchOne(EVSE.EVSE_PK);

        dslContext.insertInto(TRANSACTION_START)
            .set(TRANSACTION_START.TRANSACTION_PK, transactionId)
            .set(TRANSACTION_START.EVENT_TIMESTAMP, DateTime.now())
            .set(TRANSACTION_START.EVSE_PK, connectorPk)
            .set(TRANSACTION_START.ID_TAG, KNOWN_OCPP_TAG)
            .set(TRANSACTION_START.START_TIMESTAMP, DateTime.now())
            .set(TRANSACTION_START.START_VALUE, "1000")
            .execute();
    }

    private Record2<DateTime, DateTime> fetchActivity(String chargeBoxId) {
        return dslContext.select(CHARGE_BOX.LAST_OCPP_MESSAGE_TIMESTAMP, CHARGE_BOX.LAST_WS_PONG_TIMESTAMP)
            .from(CHARGE_BOX)
            .where(CHARGE_BOX.CHARGE_BOX_ID.eq(chargeBoxId))
            .fetchOne();
    }

    private static void assertSameInstant(DateTime expected, DateTime actual) {
        Assertions.assertNotNull(actual);
        Assertions.assertEquals(expected.getMillis(), actual.getMillis());
    }

    private static UpdateChargeboxParams updateChargeboxParams() {
        return UpdateChargeboxParams.builder()
            .chargeBoxId(KNOWN_CHARGE_BOX_ID)
            .ocppProtocol(OcppProtocol.V_16_JSON)
            .lastOcppMessageTimestamp(DateTime.now())
            .vendor("vendor")
            .model("model")
            .build();
    }

    private static InsertConnectorStatusParams connectorStatusParams() {
        return connectorStatusParams(1);
    }

    private static InsertConnectorStatusParams connectorStatusParams(int connectorId) {
        return InsertConnectorStatusParams.builder()
            .chargeBoxId(KNOWN_CHARGE_BOX_ID)
            .connectorId(connectorId)
            .timestamp(DateTime.now())
            .status("Available")
            .errorCode("NoError")
            .build();
    }

    private static InsertTransactionParams insertTransactionParams() {
        return InsertTransactionParams.builder()
            .chargeBoxId(KNOWN_CHARGE_BOX_ID)
            .connectorId(1)
            .idTag(KNOWN_OCPP_TAG)
            .startTimestamp(DateTime.now())
            .startMeterValue("1000")
            .eventTimestamp(DateTime.now())
            .build();
    }

    private static UpdateTransactionParams updateTransactionParams(int transactionId) {
        return UpdateTransactionParams.builder()
            .chargeBoxId(KNOWN_CHARGE_BOX_ID)
            .transactionId(transactionId)
            .stopTimestamp(DateTime.now())
            .stopMeterValue("1100")
            .stopReason("Local")
            .eventActor(TransactionStopEventActor.station)
            .eventTimestamp(DateTime.now())
            .build();
    }
}
