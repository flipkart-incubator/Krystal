package com.flipkart.krystal.krystex;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.flipkart.krystal.vajram.exception.VajramDefinitionException;
import org.junit.jupiter.api.Test;

/**
 * Regression test for issue #313: two vajrams whose class simple names are identical resolve to the
 * same {@link com.flipkart.krystal.core.VajramID}. Previously the second definition was silently
 * dropped during registration, and the collision later surfaced as an opaque {@link
 * StackOverflowError} while the kryon subgraph was being built. Loading such a graph must now fail
 * fast with a clear {@link VajramDefinitionException}.
 */
class DuplicateVajramIdTest {

  @Test
  void loadingTwoVajramsWithTheSameId_failsWithClearError() {
    assertThatThrownBy(
            () ->
                VajramGraph.builder()
                    .loadFromPackage("com.flipkart.krystal.krystex.test_duplicate_vajrams")
                    .build())
        .isInstanceOf(VajramDefinitionException.class)
        .hasMessageContaining("same vajram id")
        .hasMessageContaining("DuplicateIdVajram");
  }

  @Test
  void loadingASingleVajramId_doesNotThrow() {
    // Only one DuplicateIdVajram lives under pkg1, so there is no collision and the duplicate-id
    // check must stay out of the way. This guards against the check wrongly rejecting the same
    // vajram being discovered more than once.
    assertThatCode(
            () ->
                VajramGraph.builder()
                    .loadFromPackage("com.flipkart.krystal.krystex.test_duplicate_vajrams.pkg1")
                    .build())
        .doesNotThrowAnyException();
  }
}
