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

import de.rwth.idsg.steve.SteveException;
import de.rwth.idsg.steve.ocpp.OcppProtocol;
import de.rwth.idsg.steve.ocpp.OcppSecurityProfile;
import de.rwth.idsg.steve.repository.AddressRepository;
import de.rwth.idsg.steve.repository.ChargePointRepository;
import de.rwth.idsg.steve.repository.dto.ChargePoint;
import de.rwth.idsg.steve.repository.dto.ChargePointRegistration;
import de.rwth.idsg.steve.repository.dto.ChargePointSelect;
import de.rwth.idsg.steve.repository.dto.ConnectorStatus;
import de.rwth.idsg.steve.utils.DateTimeUtils;
import de.rwth.idsg.steve.utils.JsonUtils;
import de.rwth.idsg.steve.web.dto.ChargePointFormForCreate;
import de.rwth.idsg.steve.web.dto.ChargePointFormForUpdate;
import de.rwth.idsg.steve.web.dto.ChargePointQueryForm;
import de.rwth.idsg.steve.web.dto.ChargePointQueryForm.ChargeBoxIdMatchType;
import jooq.steve.db.enums.EvseTopologySource;
import jooq.steve.db.tables.records.ChargeBoxRecord;
import jooq.steve.db.tables.records.EvseConnectorRecord;
import jooq.steve.db.tables.records.EvseRecord;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import ocpp.cs._2015._10.RegistrationStatus;
import org.apache.commons.lang3.StringUtils;
import org.joda.time.DateTime;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.JSON;
import org.jooq.Record1;
import org.jooq.Record5;
import org.jooq.Result;
import org.jooq.SelectConditionStep;
import org.jooq.SelectQuery;
import org.jooq.Table;
import org.jooq.exception.DataAccessException;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Repository;
import org.springframework.util.CollectionUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static de.rwth.idsg.steve.utils.CustomDSL.date;
import static de.rwth.idsg.steve.utils.CustomDSL.includes;
import static jooq.steve.db.tables.ChargeBox.CHARGE_BOX;
import static jooq.steve.db.tables.ConnectorStatus.CONNECTOR_STATUS;
import static jooq.steve.db.tables.Evse.EVSE;
import static jooq.steve.db.tables.EvseConnector.EVSE_CONNECTOR;

/**
 * @author Sevket Goekay <sevketgokay@gmail.com>
 * @since 14.08.2014
 */
@Slf4j
@Repository
@RequiredArgsConstructor
public class ChargePointRepositoryImpl implements ChargePointRepository {

    private final DSLContext ctx;
    private final AddressRepository addressRepository;

    @Override
    public Optional<ChargePointRegistration> getRegistration(String chargeBoxId) {
        var status = ctx.select(
                            CHARGE_BOX.CHARGE_BOX_PK,
                            CHARGE_BOX.CHARGE_BOX_ID,
                            CHARGE_BOX.REGISTRATION_STATUS,
                            CHARGE_BOX.SECURITY_PROFILE,
                            CHARGE_BOX.AUTH_PASSWORD,
                            CHARGE_BOX.OCPP_CONFIGURATION,
                            CHARGE_BOX.CHARGE_POINT_SERIAL_NUMBER)
                        .from(CHARGE_BOX)
                        .where(CHARGE_BOX.CHARGE_BOX_ID.eq(chargeBoxId))
                        .fetch()
                        .map(rec -> new ChargePointRegistration(
                            rec.value1(),
                            rec.value2(),
                            rec.value3(),
                            OcppSecurityProfile.fromValue(rec.value4()),
                            rec.value5(),
                            JsonUtils.toObjectNode(rec.value6()),
                            rec.value7()
                        ));

        return status.isEmpty()
            ? Optional.empty()
            : Optional.ofNullable(status.getFirst());
    }

    @Override
    public void updateBasicAuthPassword(String chargeBoxId, String encodedPwd) {
        ctx.update(CHARGE_BOX)
            .set(CHARGE_BOX.AUTH_PASSWORD, encodedPwd)
            .where(CHARGE_BOX.CHARGE_BOX_ID.equal(chargeBoxId))
            .execute();
    }

    @Override
    public void updateSecurityProfile(String chargeBoxId, OcppSecurityProfile ocppSecurityProfile) {
        if (ocppSecurityProfile == null) {
            return;
        }
        ctx.update(CHARGE_BOX)
            .set(CHARGE_BOX.SECURITY_PROFILE, ocppSecurityProfile.getValue())
            .where(CHARGE_BOX.CHARGE_BOX_ID.equal(chargeBoxId))
            .execute();
    }

    @Override
    public boolean advanceCommandSequence(String chargeBoxId, long commandSequence) {
        return ctx.update(CHARGE_BOX)
            .set(CHARGE_BOX.COMMAND_SEQUENCE, commandSequence)
            .where(CHARGE_BOX.CHARGE_BOX_ID.equal(chargeBoxId))
            .and(CHARGE_BOX.COMMAND_SEQUENCE.isNull().or(CHARGE_BOX.COMMAND_SEQUENCE.lessThan(commandSequence)))
            .execute() == 1;
    }

    @Override
    public Long getCommandSequence(String chargeBoxId) {
        return ctx.select(CHARGE_BOX.COMMAND_SEQUENCE)
            .from(CHARGE_BOX)
            .where(CHARGE_BOX.CHARGE_BOX_ID.equal(chargeBoxId))
            .fetchOne(CHARGE_BOX.COMMAND_SEQUENCE);
    }

    @Override
    public void updateOcppConfiguration(String chargeBoxId, String jsonNode) {
        ctx.update(CHARGE_BOX)
            .set(CHARGE_BOX.OCPP_CONFIGURATION, JSON.json(jsonNode))
            .where(CHARGE_BOX.CHARGE_BOX_ID.equal(chargeBoxId))
            .execute();
    }

    @Override
    public List<ChargePointSelect> getChargePointSelect(OcppProtocol protocol, List<String> inStatusFilter, List<String> chargeBoxIdFilter) {
        Condition chargeBoxIdCondition = CollectionUtils.isEmpty(chargeBoxIdFilter)
            ? DSL.trueCondition()
            : CHARGE_BOX.CHARGE_BOX_ID.in(chargeBoxIdFilter);

        return ctx.select(CHARGE_BOX.CHARGE_BOX_ID, CHARGE_BOX.ENDPOINT_ADDRESS)
                  .from(CHARGE_BOX)
                  .where(CHARGE_BOX.OCPP_PROTOCOL.equal(protocol.getCompositeValue()))
                  .and(CHARGE_BOX.ENDPOINT_ADDRESS.isNotNull())
                  .and(CHARGE_BOX.REGISTRATION_STATUS.in(inStatusFilter))
                  .and(chargeBoxIdCondition)
                  .fetch()
                  .map(r -> new ChargePointSelect(protocol, r.value1(), r.value2()));
    }

    @Override
    public List<String> getChargeBoxIds() {
        return ctx.select(CHARGE_BOX.CHARGE_BOX_ID)
                  .from(CHARGE_BOX)
                  .fetch(CHARGE_BOX.CHARGE_BOX_ID);
    }

    @Override
    public Map<String, Integer> getChargeBoxIdPkPair(List<String> chargeBoxIdList) {
        return ctx.select(CHARGE_BOX.CHARGE_BOX_ID, CHARGE_BOX.CHARGE_BOX_PK)
                  .from(CHARGE_BOX)
                  .where(CHARGE_BOX.CHARGE_BOX_ID.in(chargeBoxIdList))
                  .fetchMap(CHARGE_BOX.CHARGE_BOX_ID, CHARGE_BOX.CHARGE_BOX_PK);
    }

    @Override
    public List<ChargePoint.Overview> getOverview(ChargePointQueryForm form, ChargeBoxIdMatchType chargeBoxIdMatchType) {
        return getOverviewInternal(form, chargeBoxIdMatchType)
                .map(r -> ChargePoint.Overview.builder()
                                              .chargeBoxPk(r.value1())
                                              .chargeBoxId(r.value2())
                                              .description(r.value3())
                                              .ocppProtocol(r.value4())
                                              .lastHeartbeatTimestampDT(r.value5())
                                              .lastHeartbeatTimestamp(DateTimeUtils.humanize(r.value5()))
                                              .build()
                );
    }

    @SuppressWarnings("unchecked")
    private Result<Record5<Integer, String, String, String, DateTime>> getOverviewInternal(ChargePointQueryForm form,
                                                                                           ChargeBoxIdMatchType chargeBoxIdMatchType) {
        SelectQuery selectQuery = ctx.selectQuery();
        selectQuery.addFrom(CHARGE_BOX);
        selectQuery.addSelect(
                CHARGE_BOX.CHARGE_BOX_PK,
                CHARGE_BOX.CHARGE_BOX_ID,
                CHARGE_BOX.DESCRIPTION,
                CHARGE_BOX.OCPP_PROTOCOL,
                CHARGE_BOX.LAST_HEARTBEAT_TIMESTAMP
        );

        if (form.isSetOcppVersion()) {
            // http://dev.mysql.com/doc/refman/5.7/en/pattern-matching.html
            selectQuery.addConditions(CHARGE_BOX.OCPP_PROTOCOL.like(form.getOcppVersion().getValue() + "_"));
        }

        if (form.isSetDescription()) {
            selectQuery.addConditions(includes(CHARGE_BOX.DESCRIPTION, form.getDescription()));
        }

        if (form.getChargeBoxPk() != null) {
            selectQuery.addConditions(CHARGE_BOX.CHARGE_BOX_PK.eq(form.getChargeBoxPk()));
        }

        if (form.isSetChargeBoxId()) {
            var condition = switch (chargeBoxIdMatchType) {
                case Exact -> CHARGE_BOX.CHARGE_BOX_ID.eq(form.getChargeBoxId());
                case PatternMatchLike -> includes(CHARGE_BOX.CHARGE_BOX_ID, form.getChargeBoxId());
            };
            selectQuery.addConditions(condition);
        }

        if (form.isSetNote()) {
            selectQuery.addConditions(includes(CHARGE_BOX.NOTE, form.getNote()));
        }

        switch (form.getHeartbeatPeriod()) {
            case ALL:
                break;

            case TODAY:
                selectQuery.addConditions(
                        date(CHARGE_BOX.LAST_HEARTBEAT_TIMESTAMP).eq(date(DateTime.now()))
                );
                break;

            case YESTERDAY:
                selectQuery.addConditions(
                        date(CHARGE_BOX.LAST_HEARTBEAT_TIMESTAMP).eq(date(DateTime.now().minusDays(1)))
                );
                break;

            case EARLIER:
                selectQuery.addConditions(
                        date(CHARGE_BOX.LAST_HEARTBEAT_TIMESTAMP).lessThan(date(DateTime.now().minusDays(1)))
                );
                break;

            default:
                throw new SteveException("Unknown enum type");
        }

        // Default order
        selectQuery.addOrderBy(CHARGE_BOX.CHARGE_BOX_PK.asc());

        return selectQuery.fetch();
    }

    @Override
    public ChargePoint.Details getDetails(int chargeBoxPk) {
        ChargeBoxRecord cbr = ctx.selectFrom(CHARGE_BOX)
                                 .where(CHARGE_BOX.CHARGE_BOX_PK.equal(chargeBoxPk))
                                 .fetchOne();

        if (cbr == null) {
            throw new SteveException("Charge point not found");
        }

        var address = addressRepository.get(ctx, cbr.getAddressPk());

        var evses = ctx.selectFrom(EVSE)
            .where(EVSE.CHARGE_BOX_ID.equal(cbr.getChargeBoxId()))
            .and(EVSE.EVSE_ID.notEqual(0)) // this is a virtual EVSE reserved to represent the whole station
            .orderBy(EVSE.TOPOLOGY_SOURCE, EVSE.EVSE_PK)
            .fetch();

        var evsePks = evses.stream().map(EvseRecord::getEvsePk).toList();

        Map<Integer, Result<EvseConnectorRecord>> evseConnectorsByEvsePk = evsePks.isEmpty()
            ? Collections.emptyMap()
            : ctx.selectFrom(EVSE_CONNECTOR)
                 .where(EVSE_CONNECTOR.EVSE_PK.in(evsePks))
                 .orderBy(EVSE_CONNECTOR.EVSE_PK, EVSE_CONNECTOR.CONNECTOR_ID)
                 .fetchGroups(EVSE_CONNECTOR.EVSE_PK);

        return new ChargePoint.Details(cbr, address, evses, evseConnectorsByEvsePk);
    }

    @Override
    public List<ConnectorStatus> getChargePointConnectorStatus(String chargeBoxId) {
        // find out the latest timestamp for each connector
        Field<Integer> t1Pk = CONNECTOR_STATUS.EVSE_PK.as("t1_pk");
        Field<DateTime> t1TsMax = DSL.max(CONNECTOR_STATUS.STATUS_TIMESTAMP).as("t1_ts_max");
        Table<?> t1 = ctx.select(t1Pk, t1TsMax)
                         .from(CONNECTOR_STATUS)
                         .groupBy(CONNECTOR_STATUS.EVSE_PK)
                         .asTable("t1");

        // get the status table with latest timestamps only
        Field<Integer> t2Pk = CONNECTOR_STATUS.EVSE_PK.as("t2_pk");
        Field<DateTime> t2Ts = CONNECTOR_STATUS.STATUS_TIMESTAMP.as("t2_ts");
        Field<String> t2Status = CONNECTOR_STATUS.STATUS.as("t2_status");
        Field<String> t2Error = CONNECTOR_STATUS.ERROR_CODE.as("t2_error");
        Table<?> t2 = ctx.selectDistinct(t2Pk, t2Ts, t2Status, t2Error)
                         .from(CONNECTOR_STATUS)
                         .join(t1)
                            .on(CONNECTOR_STATUS.EVSE_PK.equal(t1.field(t1Pk)))
                            .and(CONNECTOR_STATUS.STATUS_TIMESTAMP.equal(t1.field(t1TsMax)))
                         .asTable("t2");

        List<Condition> conditions = new ArrayList<>();
        conditions.add(EVSE.TOPOLOGY_SOURCE.eq(EvseTopologySource.ocpp1));

        // https://github.com/steve-community/steve/issues/691
        conditions.add(CHARGE_BOX.REGISTRATION_STATUS.eq(RegistrationStatus.ACCEPTED.value()));

        if (StringUtils.isNotBlank(chargeBoxId)) {
            conditions.add(CHARGE_BOX.CHARGE_BOX_ID.eq(chargeBoxId));
        }

        return ctx.select(
                        CHARGE_BOX.CHARGE_BOX_PK,
                        EVSE.CHARGE_BOX_ID,
                        EVSE.EVSE_ID,
                        t2.field(t2Ts),
                        t2.field(t2Status),
                        t2.field(t2Error),
                        CHARGE_BOX.OCPP_PROTOCOL)
                  .from(t2)
                  .join(EVSE)
                        .on(EVSE.EVSE_PK.eq(t2.field(t2Pk)))
                  .join(CHARGE_BOX)
                        .on(CHARGE_BOX.CHARGE_BOX_ID.eq(EVSE.CHARGE_BOX_ID))
                  .where(conditions)
                  .orderBy(t2.field(t2Ts).desc())
                  .fetch()
                  .map(r -> ConnectorStatus.builder()
                                           .chargeBoxPk(r.value1())
                                           .chargeBoxId(r.value2())
                                           .connectorId(r.value3())
                                           .timeStamp(DateTimeUtils.humanize(r.value4()))
                                           .statusTimestamp(r.value4())
                                           .status(r.value5())
                                           .errorCode(r.value6())
                                           .ocppProtocol(r.value7() == null ? null : OcppProtocol.fromCompositeValue(r.value7()))
                                           .build()
                  );
    }

    @Override
    public List<Integer> getNonZeroConnectorIds(String chargeBoxId) {
        return ctx.select(EVSE.EVSE_ID)
                  .from(EVSE)
                  .where(EVSE.CHARGE_BOX_ID.equal(chargeBoxId))
                  .and(EVSE.TOPOLOGY_SOURCE.eq(EvseTopologySource.ocpp1))
                  .and(EVSE.EVSE_ID.notEqual(0))
                  .fetch(EVSE.EVSE_ID);
    }

    @Override
    public void addChargePointList(List<String> chargeBoxIdList) {
        List<ChargeBoxRecord> batch = chargeBoxIdList.stream()
                                                     .map(s -> ctx.newRecord(CHARGE_BOX)
                                                                  .setChargeBoxId(s)
                                                                  .setInsertConnectorStatusAfterTransactionMsg(false))
                                                     .collect(Collectors.toList());

        ctx.batchInsert(batch).execute();
    }

    @Override
    public int addChargePoint(ChargePointFormForCreate form) {
        return ctx.transactionResult(configuration -> {
            DSLContext ctx = DSL.using(configuration);
            try {
                Integer addressId = addressRepository.updateOrInsert(ctx, form.getAddress());
                return addChargePointInternal(ctx, form, addressId);

            } catch (DataAccessException e) {
                throw new SteveException("Failed to add the charge point with chargeBoxId '%s'",
                        form.getChargeBoxId(), e);
            }
        });
    }

    @Override
    public void updateChargePoint(ChargePointFormForUpdate form) {
        ctx.transaction(configuration -> {
            DSLContext ctx = DSL.using(configuration);
            try {
                Integer addressId = addressRepository.updateOrInsert(ctx, form.getAddress());
                updateChargePointInternal(ctx, form, addressId);
                updateDeviceModel(ctx, form);

            } catch (DataAccessException e) {
                throw new SteveException("Failed to update the charge point with chargeBoxId '%s'",
                        form.getChargeBoxId(), e);
            }
        });
    }

    @Override
    public void deleteChargePoint(int chargeBoxPk) {
        ctx.transaction(configuration -> {
            DSLContext ctx = DSL.using(configuration);
            try {
                addressRepository.delete(ctx, selectAddressId(chargeBoxPk));
                deleteChargePointInternal(ctx, chargeBoxPk);

            } catch (DataAccessException e) {
                throw new SteveException("Failed to delete the charge point", e);
            }
        });
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private SelectConditionStep<Record1<Integer>> selectAddressId(int chargeBoxPk) {
        return ctx.select(CHARGE_BOX.ADDRESS_PK)
                  .from(CHARGE_BOX)
                  .where(CHARGE_BOX.CHARGE_BOX_PK.eq(chargeBoxPk));
    }

    private int addChargePointInternal(DSLContext ctx, ChargePointFormForCreate form, Integer addressPk) {
        var query = ctx.insertInto(CHARGE_BOX)
                       .set(CHARGE_BOX.CHARGE_BOX_ID, form.getChargeBoxId())
                       .set(CHARGE_BOX.DESCRIPTION, form.getDescription())
                       .set(CHARGE_BOX.INSERT_CONNECTOR_STATUS_AFTER_TRANSACTION_MSG, form.getInsertConnectorStatusAfterTransactionMsg())
                       .set(CHARGE_BOX.REGISTRATION_STATUS, form.getRegistrationStatus().value())
                       .set(CHARGE_BOX.NOTE, form.getNote())
                       .set(CHARGE_BOX.ADMIN_ADDRESS, form.getAdminAddress())
                       .set(CHARGE_BOX.SECURITY_PROFILE, form.getSecurityProfile().getValue());

        if (!StringUtils.isEmpty(form.getAuthPassword())) {
            query = query.set(CHARGE_BOX.AUTH_PASSWORD, form.getAuthPassword());
        }

        return query.set(CHARGE_BOX.ADDRESS_PK, addressPk)
                    .returning(CHARGE_BOX.CHARGE_BOX_PK)
                    .fetchOne()
                    .getChargeBoxPk();
    }

    private static void updateChargePointInternal(DSLContext ctx, ChargePointFormForUpdate form, Integer addressPk) {
       var query = ctx.update(CHARGE_BOX)
                      .set(CHARGE_BOX.DESCRIPTION, form.getDescription())
                      .set(CHARGE_BOX.INSERT_CONNECTOR_STATUS_AFTER_TRANSACTION_MSG, form.getInsertConnectorStatusAfterTransactionMsg())
                      .set(CHARGE_BOX.REGISTRATION_STATUS, form.getRegistrationStatus().value())
                      .set(CHARGE_BOX.NOTE, form.getNote())
                      .set(CHARGE_BOX.ADMIN_ADDRESS, form.getAdminAddress())
                      .set(CHARGE_BOX.SECURITY_PROFILE, form.getSecurityProfile().getValue());

        if (!StringUtils.isEmpty(form.getAuthPassword())) {
            query = query.set(CHARGE_BOX.AUTH_PASSWORD, form.getAuthPassword());
        }

        query.set(CHARGE_BOX.ADDRESS_PK, addressPk)
             .where(CHARGE_BOX.CHARGE_BOX_PK.equal(form.getChargeBoxPk()))
             .execute();
    }

    private static void updateDeviceModel(DSLContext ctx, ChargePointFormForUpdate form) {
        var evses = form.getDeviceModelForm().getEvses();
        if (CollectionUtils.isEmpty(evses)) {
            return;
        }

        // EVSE scoping:
        // chargeBoxId comes from a readonly form input and can still be tampered with in the request. A submit with
        // chargeBoxPk for station A and chargeBoxId for station B would update station A's normal fields while applying
        // device-model changes to station B's EVSEs/connectors. Let's make sure that chargeBox ID and PK belong to the
        // same station.
        String chargeBoxId = ctx.select(CHARGE_BOX.CHARGE_BOX_ID)
            .from(CHARGE_BOX)
            .where(CHARGE_BOX.CHARGE_BOX_PK.eq(form.getChargeBoxPk()))
            .and(CHARGE_BOX.CHARGE_BOX_ID.eq(form.getChargeBoxId()))
            .fetchOne(CHARGE_BOX.CHARGE_BOX_ID);

        if (chargeBoxId == null) {
            return;
        }

        for (var evse : evses) {
            ctx.update(EVSE)
                .set(EVSE.EVSE_ID_EXTERNAL, blankToNull(evse.getEvseIdExternal()))
                .where(EVSE.EVSE_PK.eq(evse.getEvsePk()))
                .and(EVSE.EVSE_ID.eq(evse.getEvseId()))
                .and(EVSE.CHARGE_BOX_ID.eq(chargeBoxId))
                .execute();

            if (evse.getConnectors() == null) {
                continue;
            }

            // EVSE-connector scoping:
            // to prevent evsePk claims in this form not belonging to the parent chargeBoxId
            var evsePkSelect = ctx.select(EVSE.EVSE_PK)
                .from(EVSE)
                .where(EVSE.EVSE_PK.eq(evse.getEvsePk()))
                .and(EVSE.EVSE_ID.eq(evse.getEvseId()))
                .and(EVSE.CHARGE_BOX_ID.eq(chargeBoxId));

            for (var connector : evse.getConnectors()) {
                ctx.update(EVSE_CONNECTOR)
                    .set(EVSE_CONNECTOR.CONNECTOR_TYPE, getNameSafely(connector.getConnectorType()))
                    .set(EVSE_CONNECTOR.CONNECTOR_FORMAT, getNameSafely(connector.getConnectorFormat()))
                    .set(EVSE_CONNECTOR.POWER_TYPE, getNameSafely(connector.getPowerType()))
                    .set(EVSE_CONNECTOR.MAX_VOLTAGE, connector.getMaxVoltage())
                    .set(EVSE_CONNECTOR.MAX_AMPERAGE, connector.getMaxAmperage())
                    .set(EVSE_CONNECTOR.MAX_ELECTRIC_POWER, connector.getMaxElectricPower())
                    .where(EVSE_CONNECTOR.EVSE_CONNECTOR_PK.eq(connector.getEvseConnectorPk()))
                    .and(EVSE_CONNECTOR.CONNECTOR_ID.eq(connector.getConnectorId()))
                    .and(EVSE_CONNECTOR.EVSE_PK.in(evsePkSelect))
                    .execute();
            }
        }
    }

    private void deleteChargePointInternal(DSLContext ctx, int chargeBoxPk) {
        ctx.delete(CHARGE_BOX)
           .where(CHARGE_BOX.CHARGE_BOX_PK.equal(chargeBoxPk))
           .execute();
    }

    private static String getNameSafely(Enum<?> enumType) {
        return enumType == null ? null : enumType.name();
    }

    private static String blankToNull(String value) {
        return StringUtils.isBlank(value) ? null : value;
    }
}
