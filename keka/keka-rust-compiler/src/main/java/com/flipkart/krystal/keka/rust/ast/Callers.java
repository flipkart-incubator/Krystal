package com.flipkart.krystal.keka.rust.ast;

import java.util.List;

/** Declares which Vajrams may invoke a Vajram and metadata attached to that access declaration. */
public sealed interface Callers {

  List<VajramAnnotation> annotations();

  /** {@code permit `annotation public}. */
  record Public(List<VajramAnnotation> annotations) implements Callers {}

  /**
   * {@code permit private}, {@code package} or {@code module}: the same file, the same package, or
   * the same compilation unit. A vajram without {@code permit} is {@code module}.
   */
  record Level(List<VajramAnnotation> annotations, String level) implements Callers {

    public static final String PRIVATE = "private";
    public static final String PACKAGE = "package";
    public static final String MODULE = "module";
  }

  /** {@code permit (`annotationA vajramA, `annotationB vajramB)}. */
  record Named(List<Caller> callers) implements Callers {

    @Override
    public List<VajramAnnotation> annotations() {
      return callers.stream().flatMap(caller -> caller.annotations().stream()).toList();
    }
  }

  /** One named caller and the annotations attached directly to it. */
  record Caller(List<VajramAnnotation> annotations, String name) {}
}
