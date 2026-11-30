package com.flipkart.krystal.krystex;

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
                    .loadFromPackage(
                        "com.flipkart.krystal.krystex.test_vajrams.duplicateid")
                    .build())
        .isInstanceOf(VajramDefinitionException.class)
        .hasMessageContaining("same vajram id")
        .hasMessageContaining("DuplicateIdVajram");
  }
}
