package com.flipkart.krystal.krystex.test_vajrams.duplicateid.pkg2;

import com.flipkart.krystal.vajram.ComputeVajramDef;
import com.flipkart.krystal.vajram.Vajram;
import com.flipkart.krystal.vajram.facets.Output;

/**
 * Fixture for the duplicate-vajram-id test. Shares its simple name {@code DuplicateIdVajram} with
 * {@link com.flipkart.krystal.krystex.test_vajrams.duplicateid.pkg1.DuplicateIdVajram}. See issue
 * #313.
 */
@Vajram
public abstract class DuplicateIdVajram extends ComputeVajramDef<String> {
  interface _Inputs {
    String name();
  }

  @Output
  static String greet(String name) {
    return "Hi " + name;
  }
}
