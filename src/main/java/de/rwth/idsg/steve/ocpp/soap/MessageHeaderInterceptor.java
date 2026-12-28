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
import de.rwth.idsg.steve.ocpp.OcppSecurityProfile;
import de.rwth.idsg.steve.ocpp.ws.OcppWebSocketHandshakeHandler;
import de.rwth.idsg.steve.repository.OcppServerRepository;
import de.rwth.idsg.steve.repository.impl.ChargePointRepositoryImpl;
import de.rwth.idsg.steve.service.ChargePointActivityService;
import de.rwth.idsg.steve.service.ChargePointService;
import de.rwth.idsg.steve.web.validation.ChargeBoxIdValidator;
import lombok.extern.slf4j.Slf4j;
import ocpp.cs._2015._10.RegistrationStatus;
import org.apache.commons.lang3.StringUtils;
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
import org.jetbrains.annotations.Nullable;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Component;

import javax.xml.namespace.QName;
import java.net.URI;
import java.net.URISyntaxException;

import static org.apache.cxf.ws.addressing.JAXWSAConstants.ADDRESSING_PROPERTIES_INBOUND;

/**
 * 1. Validates the chargeBoxId and checks the registration of a station. Unknown stations are auto-registered, if
 * enabled. Operations other than BootNotification are only allowed, if the registration status is Accepted.
 * <p>
 * The security profiles are defined only for OCPP-J and we cannot authenticate a station over SOAP. Therefore, all
 * messages (including BootNotification) of a station with a security profile other than 0 are rejected. Otherwise,
 * SOAP would be a way around the checks that {@link OcppWebSocketHandshakeHandler} does for the same station.
 * <p>
 * 2. Intercepts incoming OCPP messages to update the endpoint address ("From" field of the WS-A header) in DB. We send
 * our requests to this address, so only an http(s) address of a station with registration status Accepted or Pending is
 * saved. These are the stations we allow operations for. A Pending station sends only BootNotifications.
 * And the absence of the field is not a deal breaker anymore. But, as a side effect, the user will not be able
 * to send commands to the charging station, since the DB call to list the charge points will filter it out. See
 * {@link ChargePointRepositoryImpl#getChargePointSelect(OcppProtocol, java.util.List, java.util.List)}.
 * <p>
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
        var registrationMaybe = chargePointService.getRegistration(chargeBoxId);
        var isBoot = BOOT_OPERATION_NAME.equals(opName.getLocalPart());

        if (registrationMaybe.isEmpty()) {
            if (isBoot) {
                return; // nothing to update for an unknown station. CentralSystemService16_Service responds with Rejected
            }
            throw createAuthFault(opName);
        }
        var registration = registrationMaybe.get();

        // Same as WebSocket handshake: the station might use a different uppercase/lowercase configuration than the
        // database, which is case-insensitive. Use the value from DB from here on, also as the parameter of the service.
        var chargeBoxIdFromDB = registration.chargeBoxId();
        if (!chargeBoxIdFromDB.equals(chargeBoxId)) {
            setChargeBoxId(message, chargeBoxIdFromDB);
        }

        if (registration.securityProfile() != OcppSecurityProfile.Profile_0) {
            log.warn("ChargeBoxId '{}' is configured for security profile {}, which is not supported over SOAP. Rejecting.", chargeBoxIdFromDB, registration.securityProfile());
            throw createAuthFault(opName);
        }

        var status = registration.registrationStatus();
        var isAccepted = status == RegistrationStatus.ACCEPTED;
        if (!isAccepted && !isBoot) {
            throw createAuthFault(opName);
        }

        // -------------------------------------------------------------------------
        // 2. update endpoint
        // -------------------------------------------------------------------------
        var mayReceiveRequests = isAccepted || status == RegistrationStatus.PENDING;
        String endpointAddress = mayReceiveRequests ? getEndpointAddress(message, chargeBoxIdFromDB) : null;
        if (endpointAddress != null) {
            taskExecutor.execute(() -> {
                try {
                    ocppServerRepository.updateEndpointAddress(chargeBoxIdFromDB, endpointAddress);
                } catch (Exception e) {
                    log.error("Exception occurred", e);
                }
            });
        }

        // -------------------------------------------------------------------------
        // 3. update last heartbeat, i.e. the time of the last OCPP message of any kind
        // -------------------------------------------------------------------------

        // Only for stations in the database (we returned early for the others), otherwise any caller could fill the
        // memory with made-up ids. This includes a BootNotification of a station that is not accepted.
        chargePointActivityService.ocppMessageReceived(chargeBoxIdFromDB);
    }

    private static String getChargeBoxId(Message message) {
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

    private static void setChargeBoxId(Message message, String chargeBoxId) {
        MessageContentsList lst = MessageContentsList.getContentsList(message);
        MessageInfo mi = (MessageInfo) message.get("org.apache.cxf.service.model.MessageInfo");
        for (MessagePartInfo mpi : mi.getMessageParts()) {
            if (CHARGEBOX_ID_HEADER.equals(mpi.getName().getLocalPart())) {
                lst.put(mpi, chargeBoxId);
            }
        }
    }

    @Nullable
    private static String getEndpointAddress(Message message, String chargeBoxId) {
        var addressProp = (AddressingProperties) message.get(ADDRESSING_PROPERTIES_INBOUND);
        if (addressProp == null) {
            return null;
        }

        var from = addressProp.getFrom();
        if (ContextUtils.isGenericAddress(from)) {
            return null;
        }

        var addressRaw = from.getAddress().getValue();
        if (StringUtils.isEmpty(addressRaw)) {
            return null;
        }

        var address = addressRaw.strip();
        if (!isHttpAddress(address)) {
            log.warn("ChargeBoxId '{}' sent invalid endpoint address '{}', ignoring it", chargeBoxId, address);
            return null;
        }

        return address;
    }

    private static boolean isHttpAddress(String address) {
        try {
            URI uri = new URI(address);
            boolean isHttp = "http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme());
            // not getHost(), because it is null for host names with an underscore
            return isHttp && uri.getRawAuthority() != null;
        } catch (URISyntaxException e) {
            return false;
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
