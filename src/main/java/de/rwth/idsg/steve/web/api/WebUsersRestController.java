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
package de.rwth.idsg.steve.web.api;

import de.rwth.idsg.steve.service.WebUserService;
import de.rwth.idsg.steve.web.dto.WebUserAccount;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jooq.exception.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

@Tag(name = "web-user-controller", description = "Administrative operations for manager and API login accounts")
@RestController
@RequestMapping(value = "/api/v1/webUsers", produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
@Slf4j
public class WebUsersRestController {

    private final WebUserService webUserService;

    @GetMapping
    @Operation(operationId = "listWebUsers", summary = "List manager and API accounts in ascending account ID order")
    public WebUserAccount.Page list(
        @Parameter(description = "Exclusive account ID cursor. Use nextAfter from the previous page.")
        @RequestParam(defaultValue = "0") int after,
        @Parameter(description = "Page size, from 1 to 100.")
        @RequestParam(defaultValue = "50") int limit
    ) {
        return webUserService.listAccounts(after, limit);
    }

    @GetMapping("/{webUserPk}")
    @Operation(operationId = "getWebUser", summary = "Get a manager or API account")
    public WebUserAccount.Overview get(@PathVariable int webUserPk) {
        return webUserService.getAccount(webUserPk);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(operationId = "createWebUser", summary = "Create a manager or API account")
    public WebUserAccount.Overview create(@Valid @RequestBody WebUserAccount.Create request, Principal principal) {
        return webUserService.createAccount(request, principal.getName());
    }

    @PutMapping("/{webUserPk}")
    @Operation(operationId = "updateWebUser", summary = "Update account status, API access and authorities", description = """
        Requires an API password when enabling API access for the first time or after revocation.
        Disabling API access removes the API credential. Disabling the account denies subsequent API requests.
        Existing manager browser sessions are not invalidated.
        """)
    public WebUserAccount.Overview update(@PathVariable int webUserPk,
                                          @Valid @RequestBody WebUserAccount.Update request, Principal principal) {
        return webUserService.updateAccount(webUserPk, request, principal.getName());
    }

    @DeleteMapping("/{webUserPk}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(operationId = "deleteWebUser", summary = "Delete a manager or API account")
    public void delete(@PathVariable int webUserPk, Principal principal) {
        webUserService.deleteAccount(webUserPk, principal.getName());
    }

    @PostMapping("/{webUserPk}/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(operationId = "rotateWebUserPassword", summary = "Rotate manager or API passwords", description = """
        Provide a manager password, an API password, or both. An API password can be rotated when API access
        is enabled. Existing manager browser sessions are not invalidated.
        """)
    public void rotatePassword(@PathVariable int webUserPk, @RequestBody WebUserAccount.RotatePassword request,
                               Principal principal) {
        webUserService.rotateAccountPassword(webUserPk, request, principal.getName());
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentNotValidException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ApiControllerAdvice.ApiErrorResponse invalidRequest(HttpServletRequest request) {
        return ApiControllerAdvice.createResponse(request.getRequestURI(), HttpStatus.BAD_REQUEST, "Invalid account request");
    }

    @ExceptionHandler(DataAccessException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    ApiControllerAdvice.ApiErrorResponse databaseError(HttpServletRequest request, DataAccessException exception) {
        // Database exception messages and causes can contain SQL values, including credential hashes.
        var sanitized = new IllegalStateException("Web account database operation failed");
        sanitized.setStackTrace(exception.getStackTrace());
        log.error("Web account database operation failed: method={}, path={}, SQL state class={}, exception={}",
            request.getMethod(), request.getRequestURI(), exception.sqlStateClass(),
            exception.getClass().getSimpleName(), sanitized);
        return ApiControllerAdvice.createResponse(request.getRequestURI(), HttpStatus.INTERNAL_SERVER_ERROR,
            "Account operation failed");
    }
}
