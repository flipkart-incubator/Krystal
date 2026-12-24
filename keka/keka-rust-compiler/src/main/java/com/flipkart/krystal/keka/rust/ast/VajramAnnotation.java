package com.flipkart.krystal.keka.rust.ast;

import java.util.List;
import org.jspecify.annotations.Nullable;

/** An annotation on a Vajram declaration, retaining named arguments. */
public record VajramAnnotation(String name, List<Argument> arguments) {

  /**
   * The name of an annotation's single unnamed argument, e.g. {@code POS} in {@code
   * `bindInputsBy(POS)}.
   */
  public static final String VALUE = "value";

  /** Whether any of {@code annotations} has this name. */
  public static boolean has(List<VajramAnnotation> annotations, String name) {
    return annotations.stream().anyMatch(annotation -> annotation.name().equals(name));
  }

  /** The first of {@code annotations} with this name, or null. */
  public static @Nullable VajramAnnotation find(List<VajramAnnotation> annotations, String name) {
    for (VajramAnnotation annotation : annotations) {
      if (annotation.name().equals(name)) {
        return annotation;
      }
    }
    return null;
  }

  /** The names of {@code annotations}, in order. */
  public static List<String> names(List<VajramAnnotation> annotations) {
    return annotations.stream().map(VajramAnnotation::name).toList();
  }

  /** A named annotation argument. */
  public record Argument(String name, Expr value) {}
}
