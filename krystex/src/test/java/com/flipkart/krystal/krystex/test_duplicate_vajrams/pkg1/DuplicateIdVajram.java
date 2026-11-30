package com.flipkart.krystal.krystex.test_duplicate_vajrams.pkg1;

import com.flipkart.krystal.vajram.ComputeVajramDef;
import com.flipkart.krystal.vajram.Vajram;
import com.flipkart.krystal.vajram.facets.Output;

/**
 * Fixture for the duplicate-vajram-id test. This class deliberately shares its simple name {@code
 * DuplicateIdVajram} with {@link
 * com.flipkart.krystal.krystex.test_duplicate_vajrams.pkg2.DuplicateIdVajram} in a sibling package.
 * Because a vajram id is derived from the class' simple name, loading both into the same graph must
 * fail with a clear error (see issue #313).
 *
 * <p>These fixtures live outside {@code com.flipkart.krystal.krystex.test_vajrams} on purpose, so
 * the existing graph tests that scan that whole package are not affected by the deliberate
 * collision.
 */
@Vajram
public abstract class DuplicateIdVajram extends ComputeVajramDef<String> {
  interface _Inputs {
    String name();
  }

  @Output
  static String greet(String name) {
    return "Hello " + name;
  }
}
