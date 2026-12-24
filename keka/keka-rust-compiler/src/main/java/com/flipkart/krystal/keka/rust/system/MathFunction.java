package com.flipkart.krystal.keka.rust.system;

import com.flipkart.krystal.keka.rust.ast.VajramFile;
import java.util.List;
import java.util.Optional;

/**
 * Built-in {@code `pure} functions in {@code lang.math}, called inline from logic blocks with
 * positional arguments: {@code max(a, b)}, {@code min(a, b)} (two numbers of the same type) and
 * {@code round(x)} (a float, rounded half away from zero to an {@code int64}). They are lowered
 * directly to native operations.
 */
public enum MathFunction {
  MAX("max", 2),
  MIN("min", 2),
  ROUND("round", 1);

  private static final List<String> SOURCE = List.of("lang", "math");

  private final String name;
  private final int arity;

  MathFunction(String name, int arity) {
    this.name = name;
    this.arity = arity;
  }

  public String functionName() {
    return name;
  }

  public int arity() {
    return arity;
  }

  /**
   * The function a bare call names, if it is imported ({@code import vajram max from lang.math;}).
   */
  public static Optional<MathFunction> lookup(String name, List<VajramFile.ImportDecl> imports) {
    for (MathFunction function : values()) {
      if (function.name.equals(name)
          && imports.stream()
              .anyMatch(
                  imported ->
                      imported.vajramName().equals(name)
                          && imported.sourceSegments().equals(SOURCE))) {
        return Optional.of(function);
      }
    }
    return Optional.empty();
  }
}
