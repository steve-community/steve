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
import de.rwth.idsg.steve.config.SteveProperties;
import de.rwth.idsg.steve.repository.WebUserRepository;
import de.rwth.idsg.steve.web.dto.WebUserAccount;
import jooq.steve.db.tables.records.WebUserRecord;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.jooq.JSON;
import org.jooq.exception.IntegrityConstraintViolationException;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.JdbcUserDetailsManager;
import org.springframework.security.provisioning.UserDetailsManager;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated;
import static org.springframework.security.core.context.SecurityContextHolder.getContextHolderStrategy;

/**
 * Inspired by {@link org.springframework.security.provisioning.JdbcUserDetailsManager}
 *
 * @author Sevket Goekay <sevketgokay@gmail.com>
 * @since 15.08.2024
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class WebUserService implements UserDetailsManager {

    private final ObjectMapper jacksonObjectMapper;
    private final WebUserRepository webUserRepository;
    private final SteveProperties steveProperties;
    private final PasswordEncoder passwordEncoder;
    private final SecurityContextHolderStrategy securityContextHolderStrategy = getContextHolderStrategy();

    @EventListener
    public void afterStart(ContextRefreshedEvent event) {
        if (this.hasUserWithAuthority("ADMIN")) {
            return;
        }

        var headerVal = steveProperties.getAuth().getWebApiSecret();

        var encodedApiPassword = StringUtils.isBlank(headerVal)
            ? null
            : passwordEncoder.encode(headerVal);

        var user = new WebUserRecord()
            .setUsername(steveProperties.getAuth().getUsername())
            .setPassword(passwordEncoder.encode(steveProperties.getAuth().getPassword()))
            .setApiPassword(encodedApiPassword)
            .setEnabled(true)
            .setAuthorities(toJson(AuthorityUtils.createAuthorityList("ADMIN")));

        webUserRepository.createUser(user);
    }

    @Override
    public void createUser(UserDetails user) {
        validateUserDetails(user);
        var record = toWebUserRecord(user);
        webUserRepository.createUser(record);
    }

    @Override
    public void updateUser(UserDetails user) {
        validateUserDetails(user);
        var record = toWebUserRecord(user);
        webUserRepository.updateUser(record);
    }

    @Override
    public void deleteUser(String username) {
        webUserRepository.deleteUser(username);
    }

    /**
     * Not only just an SQL Update.
     * The flow is inspired by {@link JdbcUserDetailsManager#changePassword(String, String)}
     */
    @Override
    public void changePassword(String oldPassword, String newPassword) {
        Authentication currentUser = this.securityContextHolderStrategy.getContext().getAuthentication();
        if (currentUser == null) {
            // This would indicate bad coding somewhere
            throw new AccessDeniedException(
                "Can't change password as no Authentication object found in context for current user."
            );
        }

        String username = currentUser.getName();
        webUserRepository.changePassword(username, newPassword);

        Authentication authentication = createNewAuthentication(currentUser, newPassword);
        SecurityContext context = this.securityContextHolderStrategy.createEmptyContext();
        context.setAuthentication(authentication);
        this.securityContextHolderStrategy.setContext(context);
    }

    @Override
    public boolean userExists(String username) {
        return webUserRepository.userExists(username);
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        WebUserRecord record = webUserRepository.loadUserByUsername(username);

        if (record == null) {
            throw new UsernameNotFoundException(username);
        }

        return User
            .withUsername(record.getUsername())
            .password(record.getPassword())
            .disabled(!record.getEnabled())
            .authorities(fromJson(record.getAuthorities()))
            .build();
    }

    public void deleteUser(int webUserPk) {
        webUserRepository.deleteUser(webUserPk);
    }

    public void changeStatusOfUser(String username, boolean enabled) {
        webUserRepository.changeStatusOfUser(username, enabled);
    }

    public boolean hasUserWithAuthority(String authority) {
        Integer count = webUserRepository.getUserCountWithAuthority(authority);
        return count != null && count > 0;
    }

    public UserDetails loadUserByUsernameForApi(String username) {
        WebUserRecord record = webUserRepository.loadUserByUsername(username);
        if (record == null) {
            return null;
        }

        // the builder User.password(..) does not allow null values
        String apiPassword = record.getApiPassword();
        if (apiPassword == null) {
            apiPassword = "";
        }

        return User
            .withUsername(record.getUsername())
            .password(apiPassword)
            .disabled(!record.getEnabled())
            .authorities(fromJson(record.getAuthorities()))
            .build();
    }

    public WebUserAccount.Page listAccounts(int after, int limit) {
        if (after < 0 || limit < 1 || limit > 100) {
            throw new SteveException.BadRequest("after must be non-negative and limit must be between 1 and 100");
        }
        var records = webUserRepository.listAccounts(after, limit + 1);
        var items = records.stream().limit(limit).map(this::overview).toList();
        Integer nextAfter = records.size() > limit ? items.getLast().id() : null;
        return new WebUserAccount.Page(items, nextAfter);
    }

    public WebUserAccount.Overview getAccount(int id) {
        var account = webUserRepository.findAccount(id);
        if (account == null) {
            throw new SteveException.NotFound("Account %s not found", id);
        }
        return overview(account);
    }

    public WebUserAccount.Overview createAccount(WebUserAccount.Create request, String actor) {
        String username = request.username();
        if (StringUtils.isBlank(username) || username.length() > 500 || !username.equals(username.strip())
            || username.contains(":") || username.codePoints().anyMatch(Character::isISOControl)) {
            throw new SteveException.BadRequest("Invalid username");
        }
        WebUserRecord account = new WebUserRecord()
            .setUsername(username)
            .setPassword(encodePassword(request.password()))
            .setApiPassword(resolveApiPassword(request.apiAccess(), request.apiPassword(), null))
            .setEnabled(request.enabled())
            .setAuthorities(accountAuthorities(request.authorities()));
        try {
            account.setWebUserPk(webUserRepository.insertAccount(account));
        } catch (IntegrityConstraintViolationException exception) {
            if (webUserRepository.userExists(username)) {
                throw new SteveException.AlreadyExists("Account %s already exists", username);
            }
            throw exception;
        }
        log.info("Web account {} created by {}", account.getWebUserPk(), actor);
        return overview(account);
    }

    public WebUserAccount.Overview updateAccount(int id, WebUserAccount.Update request, String actor) {
        var authorities = accountAuthorities(request.authorities());
        WebUserAccount.Overview result = webUserRepository.withLockedAccounts(accounts -> {
            WebUserRecord account = findAccount(accounts, id);
            if (!request.enabled() || !request.authorities().contains("ADMIN")) {
                protectLastAdministrator(accounts, account);
            }
            account.setEnabled(request.enabled());
            account.setAuthorities(authorities);
            account.setApiPassword(resolveApiPassword(request.apiAccess(), request.apiPassword(), account.getApiPassword()));
            account.update();
            return overview(account);
        });
        log.info("Web account {} updated by {}", id, actor);
        return result;
    }

    public void deleteAccount(int id, String actor) {
        webUserRepository.withLockedAccounts(accounts -> {
            WebUserRecord account = findAccount(accounts, id);
            if (actor.equalsIgnoreCase(account.getUsername())) {
                throw new SteveException.BadRequest("Cannot delete your own account");
            }
            protectLastAdministrator(accounts, account);
            account.delete();
            return null;
        });
        log.info("Web account {} deleted by {}", id, actor);
    }

    public void rotateAccountPassword(int id, WebUserAccount.RotatePassword request, String actor) {
        if (request.password() == null && request.apiPassword() == null) {
            throw new SteveException.BadRequest("Provide a manager password or an API password");
        }
        String password = request.password() == null ? null : encodePassword(request.password());
        String apiPassword = request.apiPassword() == null ? null : encodePassword(request.apiPassword());
        webUserRepository.withLockedAccounts(accounts -> {
            WebUserRecord account = findAccount(accounts, id);
            if (password != null) {
                account.setPassword(password);
            }
            if (apiPassword != null) {
                if (account.getApiPassword() == null) {
                    throw new SteveException.BadRequest("API access is disabled for this account");
                }
                account.setApiPassword(apiPassword);
            }
            account.update();
            return null;
        });
        log.info("Credentials for web account {} rotated by {}", id, actor);
    }

    private WebUserAccount.Overview overview(WebUserRecord account) {
        return new WebUserAccount.Overview(account.getWebUserPk(), account.getUsername(), account.getEnabled(),
            account.getApiPassword() != null, List.of(fromJson(account.getAuthorities())));
    }

    private static WebUserRecord findAccount(List<WebUserRecord> accounts, int id) {
        return accounts.stream()
            .filter(account -> account.getWebUserPk() == id)
            .findFirst()
            .orElseThrow(() -> new SteveException.NotFound("Account %s not found", id));
    }

    private void protectLastAdministrator(List<WebUserRecord> accounts, WebUserRecord account) {
        if (isEnabledAdministrator(account)
            && accounts.stream().noneMatch(other -> other != account && isEnabledAdministrator(other))) {
            throw new SteveException.BadRequest("Cannot remove the last enabled administrator");
        }
    }

    private boolean isEnabledAdministrator(WebUserRecord account) {
        return account.getEnabled() && List.of(fromJson(account.getAuthorities())).contains("ADMIN");
    }

    private JSON accountAuthorities(Set<String> authorities) {
        if (authorities == null || authorities.stream().anyMatch(authority -> !"ADMIN".equals(authority))) {
            throw new SteveException.BadRequest("Only the ADMIN authority is supported");
        }
        return toJson(AuthorityUtils.createAuthorityList(authorities.toArray(String[]::new)));
    }

    private String resolveApiPassword(boolean apiAccess, String password, String existingHash) {
        if (!apiAccess) {
            if (password != null) {
                throw new SteveException.BadRequest("API access must be enabled to set an API password");
            }
            return null;
        }
        if (password == null && existingHash != null) {
            return existingHash;
        }
        return encodePassword(password);
    }

    private String encodePassword(String password) {
        if (StringUtils.isBlank(password) || password.codePointCount(0, password.length()) < 12
            || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new SteveException.BadRequest("Passwords must have at least 12 characters and at most 72 bytes");
        }
        return passwordEncoder.encode(password);
    }

    private WebUserRecord toWebUserRecord(UserDetails user) {
        return new WebUserRecord()
            .setUsername(user.getUsername())
            .setPassword(user.getPassword())
            .setEnabled(user.isEnabled())
            .setAuthorities(toJson(user.getAuthorities()));
    }

    private String[] fromJson(JSON jsonArray) {
        return jacksonObjectMapper.readValue(jsonArray.data(), String[].class);
    }

    private JSON toJson(Collection<? extends GrantedAuthority> authorities) {
        Collection<String> auths = authorities.stream()
            .map(GrantedAuthority::getAuthority)
            .sorted() // keep a stable order of entries
            .collect(Collectors.toCollection(LinkedHashSet::new)); // prevent duplicates

        String str = jacksonObjectMapper.writeValueAsString(auths);
        return JSON.jsonOrNull(str);
    }

    /**
     * Lifted from {@link JdbcUserDetailsManager#validateUserDetails(UserDetails)}
     */
    private static void validateUserDetails(UserDetails user) {
        Assert.hasText(user.getUsername(), "Username may not be empty or null");
        validateAuthorities(user.getAuthorities());
    }

    /**
     * Lifted from {@link JdbcUserDetailsManager#validateAuthorities(Collection)}
     */
    private static void validateAuthorities(Collection<? extends GrantedAuthority> authorities) {
        Assert.notNull(authorities, "Authorities list must not be null");
        for (GrantedAuthority authority : authorities) {
            Assert.notNull(authority, "Authorities list contains a null entry");
            Assert.hasText(authority.getAuthority(), "getAuthority() method must return a non-empty string");
        }
    }

    /**
     * Lifted from {@link JdbcUserDetailsManager#createNewAuthentication(Authentication, String)}
     */
    private Authentication createNewAuthentication(Authentication currentAuth, String newPassword) {
        var user = this.loadUserByUsername(currentAuth.getName());
        var newAuthentication = authenticated(user, null, user.getAuthorities());
        newAuthentication.setDetails(currentAuth.getDetails());
        return newAuthentication;
    }
}
