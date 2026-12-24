package com.flipkart.krystal.keka.rust.ast;

import java.util.List;
import org.jspecify.annotations.Nullable;

/** Grammar rule {@code vajram_def}, minus the package/import decls (see {@link VajramFile}). */
public record VajramDef(
    String name,
    List<VajramAnnotation> annotations,
    List<InputDecl> inputs,
    TypeRef outputType,
    List<VajramAnnotation> outputAnnotations,
    @Nullable Callers callers,
    List<InjectionDecl> injections,
    List<ComputedFacet> computedFacets,
    OutputBlock outputBlock,
    SourceLocation location,
    boolean declaresEffect) {

  /** {@code declaresEffect}: written {@code *vajram}, so it has an effect outside its scope. */
  public VajramDef(
      String name,
      List<VajramAnnotation> annotations,
      List<InputDecl> inputs,
      TypeRef outputType,
      List<VajramAnnotation> outputAnnotations,
      @Nullable Callers callers,
      List<InjectionDecl> injections,
      List<ComputedFacet> computedFacets,
      OutputBlock outputBlock,
      SourceLocation location) {
    this(
        name,
        annotations,
        inputs,
        outputType,
        outputAnnotations,
        callers,
        injections,
        computedFacets,
        outputBlock,
        location,
        false);
  }
}
