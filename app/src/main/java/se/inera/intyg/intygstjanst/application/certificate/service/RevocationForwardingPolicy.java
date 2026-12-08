/*
 * Copyright (C) 2026 Inera AB (http://www.inera.se)
 *
 * This file is part of sklintyg (https://github.com/sklintyg).
 *
 * sklintyg is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * sklintyg is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package se.inera.intyg.intygstjanst.application.certificate.service;

import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import se.inera.intyg.intygstjanst.infrastructure.config.properties.AppProperties;
import se.inera.intyg.intygstjanst.infrastructure.config.properties.AppProperties.Revocation;
import se.inera.intyg.intygstjanst.infrastructure.config.properties.AppProperties.Revocation.NotForwarded;

/**
 * Decides whether a revocation is forwarded to the recipients a certificate was sent to, from
 * {@code app.revocation.not-forwarded}.
 */
@Service
@RequiredArgsConstructor
public class RevocationForwardingPolicy {

  private final AppProperties appProperties;

  /**
   * Returns true when an entry lists {@code type} and either has no versions, or lists {@code
   * typeVersion}. A {@code null} version, where the caller does not know it, matches only entries
   * without versions.
   */
  public boolean isForwardingSuppressed(String type, String typeVersion) {
    return notForwarded().stream()
        .filter(entry -> entry.type().equals(type))
        .anyMatch(entry -> appliesTo(entry, typeVersion));
  }

  private List<NotForwarded> notForwarded() {
    return Optional.ofNullable(appProperties.revocation())
        .map(Revocation::notForwarded)
        .orElse(List.of());
  }

  private static boolean appliesTo(NotForwarded entry, String typeVersion) {
    final List<String> versions = entry.versions();
    if (versions == null || versions.isEmpty()) {
      return true;
    }
    return typeVersion != null && versions.contains(typeVersion);
  }
}
