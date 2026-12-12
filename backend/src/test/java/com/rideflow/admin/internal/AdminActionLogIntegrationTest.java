package com.rideflow.admin.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rideflow.payment.internal.PaymentIntegrationTestBase;
import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/** Every admin write recorded, by whom and from where, and the record beyond change. */
class AdminActionLogIntegrationTest extends PaymentIntegrationTestBase {

  private static final String KILL_SWITCH = "/api/v1/admin/surge/kill-switch";

  @AfterEach
  void surgeBackOn() {
    jdbc.update("UPDATE surge_switch SET off = false");
  }

  private ResultActions killSwitch(String token, boolean on) throws Exception {
    var request =
        post(KILL_SWITCH).contentType(MediaType.APPLICATION_JSON).content("{\"on\":" + on + "}");
    return mockMvc.perform(
        token == null ? request : request.header("Authorization", "Bearer " + token));
  }

  private List<Map<String, Object>> recordedFor(UUID actor) {
    return jdbc.queryForList(
        "SELECT method, path, status, ip, occurred_at FROM admin_actions WHERE actor_id = ?"
            + " ORDER BY occurred_at, id",
        actor);
  }

  @Test
  void recordsAnAdminsWritesWithWhoWhatAndFromWhere() throws Exception {
    User admin = admin();

    killSwitch(admin.token(), true).andExpect(status().isOk());
    killSwitch(admin.token(), false).andExpect(status().isOk());

    List<Map<String, Object>> rows = recordedFor(admin.id());
    assertThat(rows).hasSize(2);
    assertThat(rows.getFirst())
        .containsEntry("method", "POST")
        .containsEntry("path", KILL_SWITCH)
        .containsEntry("status", 200)
        .containsEntry("ip", "127.0.0.1");
    assertThat(((Timestamp) rows.getFirst().get("occurred_at")).toInstant())
        .isEqualTo(CLOCK.instant());
  }

  /** An admin's write that failed is recorded with its answer. */
  @Test
  void recordsAnAdminsRefusedWriteWithItsStatus() throws Exception {
    User admin = admin();

    mockMvc
        .perform(
            post("/api/v1/admin/drivers/" + UUID.randomUUID() + "/reject")
                .header("Authorization", "Bearer " + admin.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"No such driver\"}"))
        .andExpect(status().isNotFound());

    assertThat(recordedFor(admin.id()))
        .singleElement()
        .satisfies(row -> assertThat(row).containsEntry("status", 404));
  }

  /** Refused, and not recorded: a rider could otherwise fill the table a request at a time. */
  @Test
  void leavesAnotherRolesTryOut() throws Exception {
    User rider = rider();

    killSwitch(rider.token(), true).andExpect(status().isForbidden());

    assertThat(recordedFor(rider.id())).isEmpty();
  }

  @Test
  void leavesReadsAndTokenlessRequestsOut() throws Exception {
    User admin = admin();
    Integer before = jdbc.queryForObject("SELECT count(*) FROM admin_actions", Integer.class);

    mockMvc
        .perform(get("/api/v1/admin/surge").header("Authorization", "Bearer " + admin.token()))
        .andExpect(status().isOk());
    // No token: refused before any handler, and there is no one to name.
    killSwitch(null, true).andExpect(status().isUnauthorized());

    assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_actions", Integer.class))
        .isEqualTo(before);
  }

  @Test
  void refusesToChangeOrRemoveARecord() throws Exception {
    User admin = admin();
    killSwitch(admin.token(), true).andExpect(status().isOk());

    assertThatThrownBy(
            () ->
                jdbc.update("UPDATE admin_actions SET status = 200 WHERE actor_id = ?", admin.id()))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("append-only");
    assertThatThrownBy(
            () -> jdbc.update("DELETE FROM admin_actions WHERE actor_id = ?", admin.id()))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("append-only");
    assertThatThrownBy(() -> jdbc.execute("TRUNCATE admin_actions"))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("append-only");
    assertThat(recordedFor(admin.id())).hasSize(1);
    killSwitch(admin.token(), false).andExpect(status().isOk());
  }
}
