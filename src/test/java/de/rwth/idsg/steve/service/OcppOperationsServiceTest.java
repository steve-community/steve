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

import de.rwth.idsg.steve.SteveException;
import de.rwth.idsg.steve.repository.CertificateRepository;
import de.rwth.idsg.steve.repository.ChargingProfileRepository;
import de.rwth.idsg.steve.repository.ReservationRepository;
import de.rwth.idsg.steve.web.dto.RestCallback;
import de.rwth.idsg.steve.web.dto.ocpp.SendLocalListParams;
import ocpp.cp._2015._10.UpdateStatus;
import ocpp.cp._2015._10.UpdateType;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.LinkedHashSet;
import java.util.List;

public class OcppOperationsServiceTest {

    private final ChargePointServiceClient chargePointServiceClient = Mockito.mock(ChargePointServiceClient.class);
    private final OcppTagService ocppTagService = Mockito.mock(OcppTagService.class);
    private final TransactionService transactionService = Mockito.mock(TransactionService.class);
    private final ReservationRepository reservationRepository = Mockito.mock(ReservationRepository.class);
    private final ChargingProfileRepository chargingProfileRepository = Mockito.mock(ChargingProfileRepository.class);
    private final CertificateRepository certificateRepository = Mockito.mock(CertificateRepository.class);

    private OcppOperationsService createService() {
        return new OcppOperationsService(chargePointServiceClient, ocppTagService, transactionService,
            reservationRepository, chargingProfileRepository, certificateRepository);
    }

    /**
     * The idTag lists are checked against the database by comparing the sizes: the number of
     * requested tags must match the number of tags found in the database. The database returns one
     * row per tag, so a request with a duplicated tag reported all tags as unknown, even though
     * every one of them exists. The duplicates are redundant, not unknown.
     */
    @Test
    public void sendLocalList_duplicateIdTagsInDeleteList_areAccepted() throws Exception {
        // the DB lookup is case-insensitive and returns one row per existing tag
        Mockito.when(ocppTagService.getIdTags(Mockito.anyCollection())).thenReturn(List.of("A"));

        // simulate the station answering, so that the callback latch counts down immediately
        Mockito.when(chargePointServiceClient.sendLocalList(Mockito.any(), Mockito.any()))
               .thenAnswer(invocation -> {
                   RestCallback<UpdateStatus> callback = invocation.getArgument(1);
                   callback.success(null, "CP", UpdateStatus.ACCEPTED);
                   return 1;
               });

        SendLocalListParams params = new SendLocalListParams();
        params.setChargeBoxIdList(List.of("CP"));
        params.setListVersion(2);
        params.setUpdateType(UpdateType.DIFFERENTIAL);
        params.setDeleteList(new LinkedHashSet<>(List.of("A", "A")));

        RestCallback<UpdateStatus> response = createService().sendLocalList(params);

        Assertions.assertTrue(response.getExceptionsByChargeBoxId().isEmpty());
        Assertions.assertTrue(response.getErrorResponsesByChargeBoxId().isEmpty());
        Assertions.assertEquals(UpdateStatus.ACCEPTED, response.getSuccessResponsesByChargeBoxId().get("CP"));
    }

    @Test
    public void sendLocalList_unknownIdTag_isStillRejected() {
        // the DB lookup finds only one of the two requested tags
        Mockito.when(ocppTagService.getIdTags(Mockito.anyCollection())).thenReturn(List.of("A"));

        SendLocalListParams params = new SendLocalListParams();
        params.setChargeBoxIdList(List.of("CP"));
        params.setListVersion(2);
        params.setUpdateType(UpdateType.DIFFERENTIAL);
        params.setDeleteList(new LinkedHashSet<>(List.of("A", "B")));

        Assertions.assertThrows(
            SteveException.BadRequest.class,
            () -> createService().sendLocalList(params)
        );
    }
}
