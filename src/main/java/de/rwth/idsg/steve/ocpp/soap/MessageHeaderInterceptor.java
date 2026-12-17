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

import de.rwth.idsg.steve.ocpp.OcppProtocol;
import de.rwth.idsg.steve.repository.OcppServerRepository;
import de.rwth.idsg.steve.repository.dto.ChargePointRegistration;
import de.rwth.idsg.steve.repository.impl.ChargePointRepositoryImpl;
import de.rwth.idsg.steve.service.ChargePointActivityService;
import de.rwth.idsg.steve.service.ChargePointService;
import de.rwth.idsg.steve.web.validation.ChargeBoxIdValidator;
import lombok.extern.slf4j.Slf4j;
import ocpp.cs._2015._10.RegistrationStatus;
import org.apache.cxf.binding.soap.Soap12;
import org.apache.cxf.binding.soap.SoapFault;
import org.apache.cxf.interceptor.Fault;
import org.apache.cxf.message.Message;
import org.apache.cxf.message.MessageContentsList;
import org.apache.cxf.phase.AbstractPhaseInterceptor;
import org.apache.cxf.phase.Phase;
import org.apache.cxf.service.model.MessageInfo;
import org.apache.cxf.service.model.MessagePartInfo;
import org.apache.cxf.ws.addressing.AddressingProperties;
import org.apache.cxf.ws.addressing.ContextUtils;
import org.apache.cxf.ws.addressing.EndpointReferenceType;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Component;

import javax.xml.namespace.QName;
import java.util.Optional;

import static org.apache.cxf.ws.addressing.JAXWSAConstants.ADDRESSING_PROPERTIES_INBOUND;

/**
 * 1. Validates the chargeBoxId and checks the registration of a station. Unknown stations are auto-registered, if
 * enabled. Operations other than BootNotification are only allowed, if the registration status is Accepted.
 *
 * 2. Intercepts incoming OCPP messages to update the endpoint address ("From" field of the WS-A header) in DB.
 * And the absence of the field is not a deal breaker anymore. But, as a side effect, the user will not be able
 * to send commands to the charging station, since the DB call to list the charge points will filter it out. See
 * {@link ChargePointRepositoryImpl#getChargePointSelect(OcppProtocol, java.util.List, java.util.List)}.
 *
 * 3. Remembers when the station last sent an OCPP message, see {@link ChargePointActivityService}.
 *
 * @author Sevket Goekay <sevketgokay@gmail.com>
 * @since 15.06.2015
 */
@Slf4j
@Component("MessageHeaderInterceptor")
public class MessageHeaderInterceptor extends AbstractPhaseInterceptor<Message> {

    private final OcppServerRepository ocppServerRepository;
    private final ChargePointService chargePointService;
    private final ChargePointActivityService chargePointActivityService;
    private final ChargeBoxIdValidator chargeBoxIdValidator;
    private final TaskExecutor taskExecutor;

    private static final String BOOT_OPERATION_NAME = "BootNotification";
    private static final String CHARGEBOX_ID_HEADER = "ChargeBoxIdentity";

    public MessageHeaderInterceptor(OcppServerRepository ocppServerRepository,
                                    ChargePointService chargePointService,
                                    ChargePointActivityService chargePointActivityService,
                                    ChargeBoxIdValidator chargeBoxIdValidator,
                                    TaskExecutor taskExecutor) {
        super(Phase.PRE_INVOKE);
        this.ocppServerRepository = ocppServerRepository;
        this.chargePointService = chargePointService;
        this.chargePointActivityService = chargePointActivityService;
        this.chargeBoxIdValidator = chargeBoxIdValidator;
        this.taskExecutor = taskExecutor;
    }

    @Override
    public void handleMessage(Message message) throws Fault {
        String chargeBoxId = getChargeBoxId(message);
        QName opName = message.getExchange().getBindingOperationInfo().getOperationInfo().getName();

        // -------------------------------------------------------------------------
        // 1. validate pattern and check registration
        // -------------------------------------------------------------------------

        boolean isValid = chargeBoxIdValidator.isValid(chargeBoxId);
        if (!isValid) {
            log.error("ChargeBoxId '{}' violates the configured pattern.", chargeBoxId);
            throw createAuthFault(opName);
        }

        // call this for BootNotification as well: it might auto-register the station, which must be in DB before step 2
        var status = chargePointService.getRegistration(chargeBoxId).map(ChargePointRegistration::registrationStatus);

        if (!BOOT_OPERATION_NAME.equals(opName.getLocalPart())) {
            boolean allow = status.isPresent() && status.get() == RegistrationStatus.ACCEPTED;
            if (!allow) {
                throw createAuthFault(opName);
            }
        }

        // -------------------------------------------------------------------------
        // 2. update endpoint
        // -------------------------------------------------------------------------

        taskExecutor.execute(() -> {
            try {
                String endpointAddress = getEndpointAddress(message);
                if (endpointAddress != null) {
                    ocppServerRepository.updateEndpointAddress(chargeBoxId, endpointAddress);
                }
            } catch (Exception e) {
                log.error("Exception occurred", e);
            }
        });

        // -------------------------------------------------------------------------
        // 3. update last heartbeat, i.e. the time of the last OCPP message of any kind
        // -------------------------------------------------------------------------

        // Only for stations in the database, otherwise any caller could fill the memory with made-up ids. This
        // includes a BootNotification of a station that is not accepted, which still passes the check above.
        if (status.isPresent()) {
            chargePointActivityService.ocppMessageReceived(chargeBoxId);
        }
    }

    private String getChargeBoxId(Message message) {
        MessageContentsList lst = MessageContentsList.getContentsList(message);
        if (lst != null) {
            MessageInfo mi = (MessageInfo) message.get("org.apache.cxf.service.model.MessageInfo");
            for (MessagePartInfo mpi : mi.getMessageParts()) {
                if (CHARGEBOX_ID_HEADER.equals(mpi.getName().getLocalPart())) {
                    return (String) lst.get(mpi);
                }
            }
        }
        // should not happen
        throw createSpecFault(message.getExchange().getBindingOperationInfo().getOperationInfo().getName());
    }

    private String getEndpointAddress(Message message) {
        AddressingProperties addressProp = (AddressingProperties) message.get(ADDRESSING_PROPERTIES_INBOUND);
        if (addressProp == null) {
            return null;
        }

        EndpointReferenceType from = addressProp.getFrom();
        if (ContextUtils.isGenericAddress(from)) {
            return null;
        } else {
            return from.getAddress().getValue();
        }
    }

    private static SoapFault createAuthFault(QName qName) {
        // as defined by OCPP spec
        String message = "Sender failed authentication or is not authorized to use the requested operation.";
        SoapFault sf = new SoapFault(message, Soap12.getInstance().getSender());
        sf.addSubCode(new QName(qName.getNamespaceURI(), "SecurityError"));
        return sf;
    }

    private static SoapFault createSpecFault(QName qName) {
        // as defined by OCPP spec
        String message = "Sender's message does not comply with protocol specification.";
        SoapFault sf = new SoapFault(message, Soap12.getInstance().getSender());
        sf.addSubCode(new QName(qName.getNamespaceURI(), "ProtocolError"));
        return sf;
    }
}
