package com.flipkart.krystal.keka.rust.ast;

/** A named value calculated by a Vajram before its output block. */
public sealed interface ComputedFacet permits Dependency, Field {

  /**
   * The prefix of an unnamed facet's name: an expression, {@code err} statement or vajram call
   * written directly in a vajram's body, followed by {@code ;}.
   */
  String UNNAMED_PREFIX = "__facet";

  String name();

  /** Whether this is an unnamed facet, which the source cannot refer to. */
  default boolean unnamed() {
    return name().startsWith(UNNAMED_PREFIX);
  }
}
