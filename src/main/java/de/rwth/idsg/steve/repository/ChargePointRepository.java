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
package de.rwth.idsg.steve.repository;

import de.rwth.idsg.steve.ocpp.OcppProtocol;
import de.rwth.idsg.steve.ocpp.OcppSecurityProfile;
import de.rwth.idsg.steve.repository.dto.ChargePoint;
import de.rwth.idsg.steve.repository.dto.ChargePointRegistration;
import de.rwth.idsg.steve.repository.dto.ChargePointSelect;
import de.rwth.idsg.steve.repository.dto.ConnectorStatus;
import de.rwth.idsg.steve.web.dto.ChargePointFormForCreate;
import de.rwth.idsg.steve.web.dto.ChargePointFormForUpdate;
import de.rwth.idsg.steve.web.dto.ChargePointQueryForm;
import de.rwth.idsg.steve.web.dto.ChargePointQueryForm.ChargeBoxIdMatchType;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * @author Sevket Goekay <sevketgokay@gmail.com>
 * @since 19.08.2014
 */
public interface ChargePointRepository {
    Optional<ChargePointRegistration> getRegistration(String chargeBoxId);
    void updateBasicAuthPassword(String chargeBoxId, String encodedPwd);
    void updateSecurityProfile(String chargeBoxId, OcppSecurityProfile ocppSecurityProfile);
    void updateOcppConfiguration(String chargeBoxId, String jsonNode);

    List<ChargePointSelect> getChargePointSelect(OcppProtocol protocol, List<String> inStatusFilter, List<String> chargeBoxIdFilter);

    List<String> getChargeBoxIds();
    Map<String, Integer> getChargeBoxIdPkPair(List<String> chargeBoxIdList);

    List<ChargePoint.Overview> getOverview(ChargePointQueryForm form, ChargeBoxIdMatchType chargeBoxIdMatchType);
    ChargePoint.Details getDetails(int chargeBoxPk);

    List<ConnectorStatus> getChargePointConnectorStatus(@Nullable String chargeBoxId);

    List<Integer> getNonZeroConnectorIds(String chargeBoxId);

    void addChargePointList(List<String> chargeBoxIdList);
    int addChargePoint(ChargePointFormForCreate form);
    /**
     * Stores the sequence only if it is higher than the stored one, in one atomic statement.
     *
     * @return false if it is not higher (or the station is unknown); nothing is changed then
     */
    boolean advanceCommandSequence(String chargeBoxId, long commandSequence);

    @Nullable Long getCommandSequence(String chargeBoxId);

    void updateChargePoint(ChargePointFormForUpdate form);
    void deleteChargePoint(int chargeBoxPk);
}
