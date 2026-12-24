package com.flipkart.krystal.keka.rust.ast;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Grammar rule {@code model_def}. A value model is compared field by field; an object model by
 * identity. An error model ({@code error}, declared with {@code err} in place of {@code model}) is
 * always a value model; a model declared inside an error union is an error model too.
 *
 * <p>A model written with a braced body is a tagged union: {@code variants} is non-null (and {@code
 * fields} empty). A model declared inside a union (an <i>inline variant</i>) is registered as a
 * model of its own, named {@code Union.Variant}.
 */
public record ModelDef(
    String name,
    List<VajramAnnotation> annotations,
    List<FieldDecl> fields,
    @Nullable List<Variant> variants,
    SourceLocation location,
    boolean error,
    @Nullable String implOf,
    @Nullable Callers usage,
    @Nullable ImplPermission implPermission,
    List<Method> methods) {

  public ModelDef(
      String name,
      List<VajramAnnotation> annotations,
      List<FieldDecl> fields,
      SourceLocation location) {
    this(name, annotations, fields, null, location, false);
  }

  public ModelDef(
      String name,
      List<VajramAnnotation> annotations,
      List<FieldDecl> fields,
      @Nullable List<Variant> variants,
      SourceLocation location) {
    this(name, annotations, fields, variants, location, false);
  }

  public ModelDef(
      String name,
      List<VajramAnnotation> annotations,
      List<FieldDecl> fields,
      @Nullable List<Variant> variants,
      SourceLocation location,
      boolean error) {
    this(name, annotations, fields, variants, location, error, null, null, null, List.of());
  }

  /**
   * {@code impl:} in a model's {@code permit} clause: who may implement it. {@code level} is one of
   * {@link Callers.Level}'s levels or {@code public}; otherwise {@code names} lists the models
   * allowed.
   */
  public record ImplPermission(@Nullable String level, List<String> names) {}

  /**
   * A vajram declared in a model's body. {@code vajram} is written as declared: its name is the
   * method's, and its inputs do not include {@code this} (see {@code MethodDesugarer}, which turns
   * it into an ordinary vajram named {@code Model.name}). A {@link Kind#DEFAULT_END} is named
   * {@link #DEFAULT_END_NAME}. {@code hasBody} is false for a method written with {@code ;}: every
   * implementation of the model provides it.
   */
  public record Method(Kind kind, boolean mutableThis, boolean hasBody, VajramDef vajram) {

    public String name() {
      return vajram.name();
    }

    public enum Kind {
      /** {@code vj}: borrows its value, mutably when declared {@code *vj *op}. */
      METHOD,
      /** {@code end}: a named ending vajram. It takes its value over and ends it. */
      ENDING,
      /** {@code end { ... }}: the default end, called only by the runtime. */
      DEFAULT_END
    }
  }

  /** The name the default end is registered under: {@code end} is a keyword, so no clash. */
  public static final String DEFAULT_END_NAME = "end";

  /** The method named {@code name}, if this model declares one. */
  public @Nullable Method method(String name) {
    for (Method method : methods) {
      if (method.name().equals(name)) {
        return method;
      }
    }
    return null;
  }

  /** The vajram name a method is registered under: {@code Model.method}. */
  public static String methodVajramName(String model, String method) {
    return model + "." + method;
  }

  /** Whether this model is an error model: declared with {@code err}. Always a value model. */
  public boolean isError() {
    return error;
  }

  /**
   * One entry of a union's body. {@code fields} is null for a bare name (an existing model), and
   * the declared fields (possibly none, for {@code Name()}) for a model declared inside the union.
   */
  public record Variant(String name, @Nullable List<FieldDecl> fields, SourceLocation location) {

    public boolean isInline() {
      return fields != null;
    }
  }

  /** Marks a model whose body lists variants: a tagged union. */
  public static final String UNION = "union";

  /** Whether the model is a tagged union: written with a braced body of variants. */
  public boolean isUnion() {
    return variants != null;
  }

  /** Whether the model carries the {@code `union} annotation. */
  public boolean hasUnionAnnotation() {
    return VajramAnnotation.has(annotations, UNION);
  }

  /** The name an inline variant's model is registered under: {@code Union.Variant}. */
  public static String inlineVariantName(String union, String variant) {
    return union + "." + variant;
  }

  /** The name a variant has inside an {@code is} arm: an inline variant's own name. */
  public static String shortName(String modelName) {
    int dot = modelName.lastIndexOf('.');
    return dot < 0 ? modelName : modelName.substring(dot + 1);
  }

  /**
   * One field. {@code type} may be errable ({@code T?}: a value, an error or nil); {@code
   * defaultValue} is a constant expression, or null when the field has no default.
   */
  public record FieldDecl(
      List<VajramAnnotation> annotations,
      TypeRef type,
      String name,
      @Nullable Expr defaultValue,
      SourceLocation location) {}

  /** Declares a value model: no identity, compared by contents, freely copied and shared. */
  public static final String VAL = "val";

  /** Declares an object model: it has identity, and represents a resource. */
  public static final String OBJ = "obj";

  /**
   * {@code `explicitEnd(Must)}: every value of the object model must be ended by one of its named
   * ending vajrams. A model without it is {@code May}.
   */
  public static final String EXPLICIT_END = "explicitEnd";

  public static final String MUST = "Must";

  /**
   * On an input or local of an object type: the declaration takes ownership of the value instead of
   * borrowing it.
   */
  public static final String OWN = "own";

  public boolean isObject() {
    return VajramAnnotation.has(annotations, OBJ);
  }

  /** Whether the model is {@code `explicitEnd(Must)}. */
  public boolean isExplicitEndMust() {
    VajramAnnotation annotation = VajramAnnotation.find(annotations, EXPLICIT_END);
    return annotation != null
        && annotation.arguments().size() == 1
        && annotation.arguments().get(0).value() instanceof Expr.VarUse use
        && MUST.equals(use.name());
  }
}
