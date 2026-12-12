package com.rideflow.shared.internal;

import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

/**
 * Refuses to start under {@code prod} without the token signing keys and the gateway's webhook
 * secret. Elsewhere, a missing one is made up for the process. In production that is two instances
 * with two different ones: a rider signed in on one is refused by the other, every webhook is
 * refused, and nothing says why.
 *
 * <p>The message names what is missing, never a value.
 */
@Configuration(proxyBeanMethods = false)
@Profile("prod")
class ProdSecretsGuard {

  static final List<String> REQUIRED =
      List.of(
          "rideflow.security.rsa-private-key",
          "rideflow.security.rsa-public-key",
          "rideflow.payment.webhook-secret");

  ProdSecretsGuard(Environment environment) {
    List<String> missing =
        REQUIRED.stream()
            .filter(name -> !StringUtils.hasText(environment.getProperty(name)))
            .toList();
    if (!missing.isEmpty()) {
      throw new IllegalStateException(
          "Production needs "
              + String.join(", ", missing)
              + " (infra/deploy/generate-secrets.sh makes them)");
    }
  }
}
