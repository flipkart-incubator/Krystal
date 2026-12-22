package com.flipkart.krystal.keka.rust.ast;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Grammar rule {@code type} (plus {@code non_param_type} and {@code errableType}): a possibly
 * generic, possibly errable/soon type reference, e.g. {@code Set<string>}, {@code ProductDetails?},
 * {@code Map<#batch, ProductDetails>~}, {@code string~~}. {@code mutable} is the leading {@code *}
 * ({@code *List<string>}): on an input it is a mutable borrow, on a facet or local a mutable value.
 * {@code domain} is the error domain written after {@code ?}, {@code ~} or {@code ~~} ({@code
 * User?<NotFound>}), or null when none is written. {@code vajramType} is set for the type of a
 * lambda, {@code vj (u: User): bool}, whose {@code name} is {@code vj}; {@code mutable} is then the
 * {@code *} of {@code *vj}.
 */
public record TypeRef(
    String name,
    List<TypeRef> typeArgs,
    boolean grouperType,
    boolean errable,
    boolean soon,
    boolean later,
    boolean mutable,
    @Nullable ErrDomain domain,
    @Nullable VajramType vajramType) {

  /** The inputs and output of a lambda's type. */
  public record VajramType(List<Input> inputs, TypeRef output) {

    /** A named, typed input of a lambda's type. */
    public record Input(String name, TypeRef type) {}
  }

  public TypeRef(
      String name,
      List<TypeRef> typeArgs,
      boolean grouperType,
      boolean errable,
      boolean soon,
      boolean later,
      boolean mutable,
      @Nullable ErrDomain domain) {
    this(name, typeArgs, grouperType, errable, soon, later, mutable, domain, null);
  }

  /**
   * The type of a lambda: {@code vj (inputs): output}, or {@code *vj ...} when {@code mutating}.
   */
  public static TypeRef ofVajram(List<VajramType.Input> inputs, TypeRef output, boolean mutating) {
    return new TypeRef(
        "vj",
        List.of(),
        false,
        false,
        false,
        false,
        mutating,
        null,
        new VajramType(inputs, output));
  }

  public TypeRef(
      String name,
      List<TypeRef> typeArgs,
      boolean grouperType,
      boolean errable,
      boolean soon,
      boolean later,
      boolean mutable) {
    this(name, typeArgs, grouperType, errable, soon, later, mutable, null);
  }

  public TypeRef(
      String name,
      List<TypeRef> typeArgs,
      boolean grouperType,
      boolean errable,
      boolean soon,
      boolean later) {
    this(name, typeArgs, grouperType, errable, soon, later, false);
  }

  public static TypeRef simple(String name) {
    return new TypeRef(name, List.of(), false, false, false, false);
  }
}
