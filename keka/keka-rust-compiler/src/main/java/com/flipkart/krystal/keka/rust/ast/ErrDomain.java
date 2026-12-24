package com.flipkart.krystal.keka.rust.ast;

import java.util.List;

/**
 * An errable type's error domain as written after its {@code ?}, {@code ~} or {@code ~~} (see
 * "Error domains" in the language spec). A type with no {@code <...>} has no {@code ErrDomain}:
 * what a bare type means depends on where it is written.
 */
public record ErrDomain(Kind kind, List<String> names) {

  public enum Kind {
    /** {@code <X, Y>}: exactly these errors. */
    CLOSED,
    /** {@code <>}: no local errors. */
    EMPTY,
    /** {@code <err>}: any error. */
    OPEN,
    /** {@code <_>}: inferred from the body. */
    INFERRED
  }

  public static ErrDomain of(Kind kind) {
    return new ErrDomain(kind, List.of());
  }

  /** The domain as written, for messages. */
  public String describe() {
    return switch (kind) {
      case CLOSED -> "<" + String.join(", ", names) + ">";
      case EMPTY -> "<>";
      case OPEN -> "<err>";
      case INFERRED -> "<_>";
    };
  }
}
