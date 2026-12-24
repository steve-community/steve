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
package de.rwth.idsg.steve.ocpp.task;

import de.rwth.idsg.steve.ocpp.Ocpp15AndAboveTask;
import de.rwth.idsg.steve.ocpp.OcppCallback;
import de.rwth.idsg.steve.service.OcppTagService;
import de.rwth.idsg.steve.web.dto.ocpp.SendLocalListParams;
import lombok.extern.slf4j.Slf4j;
import ocpp.cp._2015._10.AuthorizationData;
import ocpp.cp._2015._10.UpdateStatus;

import jakarta.xml.ws.AsyncHandler;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/**
 * @author Sevket Goekay <sevketgokay@gmail.com>
 * @since 09.03.2018
 */
@Slf4j
public class SendLocalListTask extends Ocpp15AndAboveTask<SendLocalListParams, UpdateStatus> {

    private final ocpp.cp._2015._10.SendLocalListRequest request;

    public SendLocalListTask(SendLocalListParams params, OcppTagService ocppTagService) {
        super(params);
        this.request = createOcpp16Request(ocppTagService);
    }

    @Override
    public OcppCallback<UpdateStatus> defaultCallback() {
        return new DefaultOcppCallback<UpdateStatus>() {
            @Override
            public void success(String chargeBoxId, UpdateStatus response) {
                addNewResponse(chargeBoxId, response.value());
            }
        };
    }

    @Override
    public ocpp.cp._2012._06.SendLocalListRequest getOcpp15Request() {
        ocpp.cp._2015._10.SendLocalListRequest ocpp16Request = getOcpp16Request();

        return new ocpp.cp._2012._06.SendLocalListRequest()
                .withListVersion(ocpp16Request.getListVersion())
                .withUpdateType(ocpp.cp._2012._06.UpdateType.fromValue(ocpp16Request.getUpdateType().value()))
                .withLocalAuthorisationList(toOcpp15(ocpp16Request.getLocalAuthorizationList()));
    }

    @Override
    public ocpp.cp._2015._10.SendLocalListRequest getOcpp16Request() {
        return request;
    }

    @Override
    public AsyncHandler<ocpp.cp._2012._06.SendLocalListResponse> getOcpp15Handler(String chargeBoxId) {
        return res -> {
            try {
                success(chargeBoxId, toOcpp16(res.get().getStatus()));
            } catch (Exception e) {
                failed(chargeBoxId, e);
            }
        };
    }

    @Override
    public AsyncHandler<ocpp.cp._2015._10.SendLocalListResponse> getOcpp16Handler(String chargeBoxId) {
        return res -> {
            try {
                success(chargeBoxId, res.get().getStatus());
            } catch (Exception e) {
                failed(chargeBoxId, e);
            }
        };
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private ocpp.cp._2015._10.SendLocalListRequest createOcpp16Request(OcppTagService ocppTagService) {
        // Deduplicate the user input at the boundary before anything is built
        // from it: the delete list goes on the wire verbatim, so a duplicated
        // tag would be sent to the station twice.
        List<String> deleteTags = params.getDeleteList().stream().distinct().toList();
        List<String> addUpdateTags = params.getAddUpdateList().stream().distinct().toList();

        // DIFFERENTIAL update
        if (params.getUpdateType() == ocpp.cp._2015._10.UpdateType.DIFFERENTIAL) {
            List<ocpp.cp._2015._10.AuthorizationData> auths = new ArrayList<>();

            // Step 1: For the idTags to be deleted, insert only the idTag
            for (String idTag : deleteTags) {
                auths.add(new ocpp.cp._2015._10.AuthorizationData().withIdTag(idTag));
            }

            // Step 2: For the idTags to be added or updated, insert them with their IdTagInfos
            auths.addAll(ocppTagService.getAuthData(addUpdateTags));

            return new ocpp.cp._2015._10.SendLocalListRequest()
                    .withListVersion(params.getListVersion())
                    .withUpdateType(params.getUpdateType())
                    .withLocalAuthorizationList(auths);

            // FULL update
        } else {
            List<AuthorizationData> values = Collections.emptyList();

            if (Boolean.FALSE.equals(params.getSendEmptyListWhenFull())) {
                values = ocppTagService.getAuthDataOfAllTags();
            }

            return new ocpp.cp._2015._10.SendLocalListRequest()
                    .withListVersion(params.getListVersion())
                    .withUpdateType(params.getUpdateType())
                    .withLocalAuthorizationList(values);
        }
    }

    private static List<ocpp.cp._2012._06.AuthorisationData> toOcpp15(
            List<ocpp.cp._2015._10.AuthorizationData> ocpp16) {
        return ocpp16.stream()
                     .map(k -> new ocpp.cp._2012._06.AuthorisationData().withIdTag(k.getIdTag())
                                                                        .withIdTagInfo(toOcpp15(k.getIdTagInfo())))
                     .collect(Collectors.toList());
    }

    private static ocpp.cp._2012._06.IdTagInfo toOcpp15(ocpp.cp._2015._10.IdTagInfo ocpp16) {
        // idTags to be deleted have no IdTagInfo
        if (ocpp16 == null) {
            return null;
        }

        return new ocpp.cp._2012._06.IdTagInfo()
                .withParentIdTag(ocpp16.getParentIdTag())
                .withExpiryDate(ocpp16.getExpiryDate())
                .withStatus(ocpp.cp._2012._06.AuthorizationStatus.fromValue(ocpp16.getStatus().value()));
    }

    private static UpdateStatus toOcpp16(ocpp.cp._2012._06.UpdateStatus status) {
        return switch (status) {
            case ACCEPTED -> UpdateStatus.ACCEPTED;
            case FAILED -> UpdateStatus.FAILED;
            case HASH_ERROR -> {
                log.warn("UpdateStatus.HASH_ERROR does not exist in OCPP 1.6. Mapping to UpdateStatus.FAILED");
                yield UpdateStatus.FAILED;
            }
            case NOT_SUPPORTED -> UpdateStatus.NOT_SUPPORTED;
            case VERSION_MISMATCH -> UpdateStatus.VERSION_MISMATCH;
        };
    }
}
