package com.rideflow.admin.internal.web;

import com.rideflow.shared.IdGenerator;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Records every admin's write to the admin API in {@code admin_actions} (V17), once it is answered:
 * who, the method and path - which name the target - the status, the address and when.
 *
 * <p>Admins' only. Anyone else is refused with a 403, and recording that too would let any rider
 * fill the table, and the disk, a request at a time.
 *
 * <p>For every endpoint under the path, those added later included, with nothing to remember in
 * each. Reads are not recorded.
 *
 * <p>After the answer, so a failure to record cannot undo an action already taken. If it happens,
 * the log has the same facts.
 */
@Component
class AdminActionLog implements HandlerInterceptor, WebMvcConfigurer {

  private static final Logger log = LoggerFactory.getLogger(AdminActionLog.class);

  private static final Set<String> READS = Set.of("GET", "HEAD", "OPTIONS");

  private static final String ADMIN = "ROLE_ADMIN";

  private final JdbcTemplate jdbc;
  private final IdGenerator ids;
  private final Clock clock;

  AdminActionLog(JdbcTemplate jdbc, IdGenerator ids, Clock clock) {
    this.jdbc = jdbc;
    this.ids = ids;
    this.clock = clock;
  }

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry.addInterceptor(this).addPathPatterns("/api/v1/admin/**");
  }

  @Override
  public void afterCompletion(
      HttpServletRequest request,
      HttpServletResponse response,
      Object handler,
      Exception exception) {
    if (READS.contains(request.getMethod())) {
      return;
    }
    // Only a valid token reaches a handler here: the filter chain answers 401 to anything else.
    Authentication who = SecurityContextHolder.getContext().getAuthentication();
    if (!(who instanceof JwtAuthenticationToken token)
        || token.getAuthorities().stream().noneMatch(a -> ADMIN.equals(a.getAuthority()))) {
      return;
    }
    UUID actor = UUID.fromString(token.getName());
    // An exception nothing turned into an answer is a 500 on its way out.
    int status = exception == null ? response.getStatus() : 500;
    // The client's address: behind the proxy, Tomcat takes it from X-Forwarded-For, trusted only
    // from a private address (server.forward-headers-strategy).
    String ip = request.getRemoteAddr();
    try {
      jdbc.update(
          """
          INSERT INTO admin_actions (id, actor_id, method, path, status, ip, occurred_at)
          VALUES (?, ?, ?, ?, ?, ?, ?)""",
          ids.newId(),
          actor,
          request.getMethod(),
          request.getRequestURI(),
          status,
          ip,
          OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
    } catch (DataAccessException e) {
      log.error(
          "Could not record admin action {} {} by {} from {}, answered {}",
          request.getMethod(),
          request.getRequestURI(),
          actor,
          ip,
          status,
          e);
    }
  }
}
