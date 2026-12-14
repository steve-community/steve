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
package de.rwth.idsg.steve.ocpp;

import de.rwth.idsg.ocpp.jaxb.RequestType;
import de.rwth.idsg.ocpp.jaxb.ResponseType;
import de.rwth.idsg.steve.ocpp.ws.data.OcppJsonError;
import de.rwth.idsg.steve.repository.dto.ChargePointSelect;
import de.rwth.idsg.steve.utils.StringUtils;
import de.rwth.idsg.steve.web.dto.ocpp.ChargePointSelection;
import lombok.Getter;
import org.joda.time.DateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.xml.ws.AsyncHandler;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Contains the context for a request/response communication and callbacks for handling responses/errors.
 *
 * @author Sevket Goekay <sevketgokay@gmail.com>
 * @since 09.03.2018
 */
@Getter
public abstract class CommunicationTask<S extends ChargePointSelection, RESPONSE> {

    private final Logger log = LoggerFactory.getLogger(getClass());

    private final UUID taskUuid = UUID.randomUUID();
    private final String operationName;
    private final TaskOrigin origin;
    private final String caller;
    private final Map<String, String> customDetails; // task-specific details
    protected final S params;

    private final Map<String, OcppVersion> versionMap;
    private final Map<String, RequestResult> resultMap;
    private final Set<String> completedStations = ConcurrentHashMap.newKeySet(); // with a response or an error

    private final DateTime startTimestamp = DateTime.now();
    private volatile DateTime endTimestamp;

    // The default initial capacity is 10. We probably won't need that much.
    private final ArrayList<OcppCallback<RESPONSE>> callbackList = new ArrayList<>(2);

    public CommunicationTask(S params) {
        this(params, Collections.emptyMap());
    }

    public CommunicationTask(S params, Map<String, String> customDetails) {
        this(params, TaskOrigin.INTERNAL, "SteVe", customDetails);
    }

    /**
     * Do not expose the constructor, make it package-private
     */
    CommunicationTask(S params, TaskOrigin origin, String caller, Map<String, String> customDetails) {
        List<ChargePointSelect> cpsList = params.getChargePointSelectList();

        this.origin = origin;
        this.caller = caller;
        this.params = params;
        this.customDetails = customDetails;

        resultMap = new HashMap<>(cpsList.size());
        versionMap = new HashMap<>(cpsList.size());
        for (ChargePointSelect cps : cpsList) {
            resultMap.put(cps.getChargeBoxId(), new RequestResult());
            versionMap.put(cps.getChargeBoxId(), cps.getOcppProtocol().getVersion());
        }

        callbackList.add(defaultCallback());
        operationName = StringUtils.getOperationName(this);
    }

    public void addCallback(OcppCallback<RESPONSE> cb) {
        callbackList.add(cb);
    }

    public boolean isFinished() {
        return endTimestamp != null;
    }

    public void addNewResponse(String chargeBoxId, String response) {
        resultMap.get(chargeBoxId).setResponse(response);
    }

    public void addNewError(String chargeBoxId, String errorMessage) {
        resultMap.get(chargeBoxId).setErrorMessage(errorMessage);
    }

    public void success(String chargeBoxId, RESPONSE response) {
        complete(chargeBoxId, c -> c.success(this, chargeBoxId, response));
    }

    public void failed(String chargeBoxId, Exception exception) {
        complete(chargeBoxId, c -> c.failed(this, chargeBoxId, exception));
    }

    /**
     * Relevant to WebSocket/JSON transport: Handle OCPP error responses (e.g., NotImplemented, NotSupported)
     * from charging stations. This iterates through all registered callbacks, not just the default one.
     */
    public void success(String chargeBoxId, OcppJsonError error) {
        complete(chargeBoxId, c -> c.success(this, chargeBoxId, error));
    }

    /**
     * Only the first result of a station counts. There can be more, because CXF reports some failures twice: it calls
     * the handler and throws the exception.
     *
     * A station is completed only after its callbacks are done. Otherwise, another station could finish the task while
     * the result of this one is still being recorded.
     */
    private void complete(String chargeBoxId, Consumer<OcppCallback<RESPONSE>> callbackAction) {
        synchronized (resultMap.get(chargeBoxId)) { // one result at a time per station
            if (completedStations.contains(chargeBoxId)) {
                log.warn("Ignoring another result of station '{}'", chargeBoxId);
                return;
            }

            for (OcppCallback<RESPONSE> c : callbackList) {
                try {
                    callbackAction.accept(c);
                } catch (Exception e) {
                    log.error("Exception occurred in OcppCallback", e);
                }
            }

            completedStations.add(chargeBoxId);
        }

        if (completedStations.size() == resultMap.size()) {
            endTimestamp = DateTime.now();
        }
    }

    public <T extends ResponseType> AsyncHandler<T> getHandler(String chargeBoxId) {
        return switch (versionMap.get(chargeBoxId)) {
            case V_12 -> getOcpp12Handler(chargeBoxId);
            case V_15 -> getOcpp15Handler(chargeBoxId);
            case V_16 -> getOcpp16Handler(chargeBoxId);
        };
    }

    public <T extends RequestType> T getOcppRequest(String chargeBoxId) {
        return switch (versionMap.get(chargeBoxId)) {
            case V_12 -> getOcpp12Request();
            case V_15 -> getOcpp15Request();
            case V_16 -> getOcpp16Request();
        };
    }

    public abstract OcppCallback<RESPONSE> defaultCallback();

    public abstract <T extends RequestType> T getOcpp12Request();
    public abstract <T extends RequestType> T getOcpp15Request();
    public abstract <T extends RequestType> T getOcpp16Request();

    public abstract <T extends ResponseType> AsyncHandler<T> getOcpp12Handler(String chargeBoxId);
    public abstract <T extends ResponseType> AsyncHandler<T> getOcpp15Handler(String chargeBoxId);
    public abstract <T extends ResponseType> AsyncHandler<T> getOcpp16Handler(String chargeBoxId);

    // -------------------------------------------------------------------------
    // Classes
    // -------------------------------------------------------------------------

    public abstract class DefaultOcppCallback<RES> implements OcppCallback<RES> {

        public abstract void success(String chargeBoxId, RES response);

        @Override
        public void success(CommunicationTask<?, RES> task, String chargeBoxId, RES response) {
            success(chargeBoxId, response);
        }

        @Override
        public void success(CommunicationTask<?, RES> task, String chargeBoxId, OcppJsonError error) {
            addNewResponse(chargeBoxId, error.toString());
        }

        @Override
        public void failed(CommunicationTask<?, RES> task, String chargeBoxId, Exception e) {
            addNewError(chargeBoxId, e.getMessage());
        }
    }
}
