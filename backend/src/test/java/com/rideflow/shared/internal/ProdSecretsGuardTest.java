package com.rideflow.shared.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class ProdSecretsGuardTest {

  private static final String[] ALL = {
    "rideflow.security.rsa-private-key=private-pem",
    "rideflow.security.rsa-public-key=public-pem",
    "rideflow.payment.webhook-secret=webhook-secret-value"
  };

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner().withUserConfiguration(ProdSecretsGuard.class);

  private ApplicationContextRunner in(String profile) {
    return runner.withInitializer(context -> context.getEnvironment().setActiveProfiles(profile));
  }

  @Test
  void startsInProductionWithEverySecret() {
    in("prod").withPropertyValues(ALL).run(context -> assertThat(context).hasNotFailed());
  }

  @Test
  void refusesToStartInProductionWithoutOne() {
    in("prod")
        .withPropertyValues(ALL)
        .withPropertyValues("rideflow.payment.webhook-secret=  ")
        .run(
            context ->
                assertThat(context)
                    .hasFailed()
                    .getFailure()
                    .rootCause()
                    .hasMessageContaining("rideflow.payment.webhook-secret")
                    .hasMessageNotContaining("rsa-private-key"));
  }

  /** Names what is missing, and shows no value of what is there. */
  @Test
  void namesEveryMissingOneAndNoValue() {
    in("prod")
        .withPropertyValues("rideflow.payment.webhook-secret=webhook-secret-value")
        .run(
            context ->
                assertThat(context)
                    .getFailure()
                    .rootCause()
                    .hasMessageContaining("rideflow.security.rsa-private-key")
                    .hasMessageContaining("rideflow.security.rsa-public-key")
                    .hasMessageNotContaining("webhook-secret-value"));
  }

  @Test
  void leavesEveryOtherProfileAlone() {
    in("local").run(context -> assertThat(context).hasNotFailed());
  }
}
