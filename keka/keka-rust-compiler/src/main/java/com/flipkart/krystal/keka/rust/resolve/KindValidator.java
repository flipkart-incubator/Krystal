package com.flipkart.krystal.keka.rust.resolve;

import com.flipkart.krystal.keka.rust.ast.ComputedFacet;
import com.flipkart.krystal.keka.rust.ast.Dependency;
import com.flipkart.krystal.keka.rust.ast.Expr;
import com.flipkart.krystal.keka.rust.ast.Field;
import com.flipkart.krystal.keka.rust.ast.InjectionDecl;
import com.flipkart.krystal.keka.rust.ast.InputDecl;
import com.flipkart.krystal.keka.rust.ast.ModelDef;
import com.flipkart.krystal.keka.rust.ast.ModelFile;
import com.flipkart.krystal.keka.rust.ast.SourceLocation;
import com.flipkart.krystal.keka.rust.ast.TypeRef;
import com.flipkart.krystal.keka.rust.ast.VajramAnnotation;
import com.flipkart.krystal.keka.rust.ast.VajramDef;
import com.flipkart.krystal.keka.rust.ast.VajramFile;
import com.flipkart.krystal.keka.rust.diag.Diagnostics;
import java.util.List;

/**
 * Checks the kinds of models (see "Type system" in the language spec): every model declares {@code
 * `val} or {@code `obj}, {@code `explicitEnd(Must)} refines {@code `obj}, and what each kind may
 * contain. Also checks where the mutability marker {@code *} may be written.
 */
final class KindValidator {

  private KindValidator() {}

  static void validate(List<VajramFile> files, SymbolTable table, Diagnostics diagnostics) {
    for (ModelFile file : table.models()) {
      validateModel(file.model(), table, diagnostics);
    }
    for (VajramFile file : files) {
      validateVajram(file, table, diagnostics);
    }
  }

  private static void validateModel(ModelDef model, SymbolTable table, Diagnostics diagnostics) {
    boolean value = VajramAnnotation.has(model.annotations(), ModelDef.VAL);
    boolean object = model.isObject();
    if (model.isError()) {
      if (value || object || VajramAnnotation.has(model.annotations(), ModelDef.EXPLICIT_END)) {
        diagnostics.error(
            model.location(),
            "Error model '"
                + model.name()
                + "' is always a value model: leave out `val, `obj and `explicitEnd");
      }
      if (model.isUnion()) {
        validateErrorUnion(model, table, diagnostics);
      }
      return;
    }
    if (value == object) {
      diagnostics.error(
          model.location(),
          value
              ? "Model '" + model.name() + "' declares both `val and `obj - choose one"
              : "Model '"
                  + model.name()
                  + "' must declare its kind: `val (a value model) or `obj (an object model)");
    }
    checkExplicitEnd(model, diagnostics);
    if (model.isExplicitEndMust() && !object) {
      diagnostics.error(
          model.location(),
          "Model '"
              + model.name()
              + "' is `explicitEnd(Must), which only an object model can be - declare it `obj");
    }
    if (model.isUnion()) {
      validateUnionKind(model, object, table, diagnostics);
    }
    for (ModelDef.FieldDecl field : model.fields()) {
      String where = "field '" + field.name() + "' of model '" + model.name() + "'";
      if (field.type().mutable()) {
        diagnostics.error(
            field.location(),
            "The type of "
                + where
                + " cannot be marked '*': mutability is chosen where a value is declared, and"
                + " applies to all its fields");
      }
      checkTypeArguments(field.type(), where, field.location(), table, diagnostics);
      if (!object && containsObject(field.type(), table)) {
        diagnostics.error(
            field.location(),
            "Value model '"
                + model.name()
                + "' cannot hold an object in "
                + where
                + ": values can be copied and sent across processes, objects cannot");
      }
      ModelDef fieldModel = table.model(field.type().name());
      if (fieldModel != null && fieldModel.isExplicitEndMust() && !model.isExplicitEndMust()) {
        diagnostics.error(
            field.location(),
            "Model '"
                + model.name()
                + "' holds '"
                + fieldModel.name()
                + "', which must be ended explicitly, in "
                + where
                + ", so it must be `explicitEnd(Must) too");
      }
    }
  }

  /**
   * A value union holds only value models; an object union may mix both. A union with a variant
   * that must be ended explicitly is {@code `explicitEnd(Must)} too.
   */
  private static void validateUnionKind(
      ModelDef union, boolean object, SymbolTable table, Diagnostics diagnostics) {
    for (String name : table.variantsOf(union)) {
      ModelDef variant = table.model(name);
      if (variant == null || table.isInlineVariant(name)) {
        continue; // inline variants take the union's kind
      }
      if (!object && variant.isObject()) {
        diagnostics.error(
            union.location(),
            "Value union '"
                + union.name()
                + "' cannot have object model '"
                + name
                + "' as a variant: declare the union `obj");
      }
      if (variant.isExplicitEndMust() && !union.isExplicitEndMust()) {
        diagnostics.error(
            union.location(),
            "Union '"
                + union.name()
                + "' has variant '"
                + name
                + "', which must be ended explicitly, so it must be `explicitEnd(Must) too");
      }
    }
  }

  /** An error union lists only error models. */
  private static void validateErrorUnion(
      ModelDef union, SymbolTable table, Diagnostics diagnostics) {
    for (String name : table.variantsOf(union)) {
      ModelDef variant = table.model(name);
      if (variant != null && !variant.isError()) {
        diagnostics.error(
            union.location(),
            "Error union '"
                + union.name()
                + "' can list only error models, but '"
                + name
                + "' is not one: declare it with 'err'");
      }
    }
  }

  private static void validateVajram(VajramFile file, SymbolTable table, Diagnostics diagnostics) {
    VajramDef vajram = file.vajram();
    for (InputDecl input : vajram.inputs()) {
      checkTypeArguments(
          input.type(), "input '" + input.name() + "'", vajram.location(), table, diagnostics);
    }
    for (InjectionDecl injection : vajram.injections()) {
      checkTypeArguments(
          injection.type(),
          "injection '" + injection.name() + "'",
          vajram.location(),
          table,
          diagnostics);
    }
    checkTypeArguments(vajram.outputType(), "the output", vajram.location(), table, diagnostics);
    for (ComputedFacet facet : vajram.computedFacets()) {
      if (facet instanceof Field field) {
        checkTypeArguments(
            field.type(), "facet '" + field.name() + "'", field.location(), table, diagnostics);
      } else if (facet instanceof Dependency dependency) {
        checkTypeArguments(
            dependency.type(),
            "facet '" + dependency.name() + "'",
            dependency.location(),
            table,
            diagnostics);
      }
    }
    if (crossesProcessBoundary(vajram)) {
      for (InputDecl input : vajram.inputs()) {
        rejectObjectAtBoundary(
            input.type(), "input '" + input.name() + "'", vajram, table, diagnostics);
      }
      rejectObjectAtBoundary(vajram.outputType(), "output", vajram, table, diagnostics);
    }
  }

  /**
   * Mutability is chosen for a whole value ({@code *List<Order>}), never for a type argument; and a
   * collection of values that must be ended explicitly would need draining, which the language
   * cannot express yet.
   */
  private static void checkTypeArguments(
      TypeRef type,
      String where,
      SourceLocation location,
      SymbolTable table,
      Diagnostics diagnostics) {
    for (TypeRef argument : type.typeArgs()) {
      if (argument.mutable()) {
        diagnostics.error(
            location,
            "A type argument of "
                + where
                + " cannot be marked '*': mark the whole value instead ('*"
                + type.name()
                + "<...>')");
      }
      ModelDef model = table.model(argument.name());
      if (model != null && model.isExplicitEndMust() && !"Call".equals(type.name())) {
        diagnostics.error(
            location,
            "The type of "
                + where
                + " holds '"
                + model.name()
                + "', which must be ended explicitly, in a '"
                + type.name()
                + "': containers of such values are not supported yet");
      }
      checkTypeArguments(argument, where, location, table, diagnostics);
    }
  }

  /**
   * {@code `explicitEnd} is written on a model only as {@code `explicitEnd(Must)}: a model without
   * it is {@code May}, and {@code Unknown} is for type parameters. {@code `MustConsume} was its old
   * name.
   */
  private static void checkExplicitEnd(ModelDef model, Diagnostics diagnostics) {
    if (VajramAnnotation.has(model.annotations(), "MustConsume")) {
      diagnostics.error(
          model.location(),
          "`MustConsume is now `explicitEnd(Must): write that on model '" + model.name() + "'");
    }
    VajramAnnotation annotation = VajramAnnotation.find(model.annotations(), ModelDef.EXPLICIT_END);
    if (annotation == null || model.isExplicitEndMust()) {
      return;
    }
    String written =
        annotation.arguments().size() == 1
                && annotation.arguments().get(0).value() instanceof Expr.VarUse use
            ? use.name()
            : "";
    diagnostics.error(
        model.location(),
        switch (written) {
          case "May" ->
              "Model '"
                  + model.name()
                  + "' is `explicitEnd(May) by default: only `explicitEnd(Must) is written on a"
                  + " model";
          case "Unknown" ->
              "`explicitEnd(Unknown) is written only on type parameters, not on model '"
                  + model.name()
                  + "'";
          default ->
              "Model '"
                  + model.name()
                  + "' must write `explicitEnd(Must): Must, May and Unknown are its only values,"
                  + " and only Must is written on a model";
        });
  }

  /** A vajram that other processes call: {@code permit `outsideProcess ...}. */
  private static boolean crossesProcessBoundary(VajramDef vajram) {
    return vajram.callers() != null
        && VajramAnnotation.has(vajram.callers().annotations(), "outsideProcess");
  }

  private static void rejectObjectAtBoundary(
      TypeRef type, String what, VajramDef vajram, SymbolTable table, Diagnostics diagnostics) {
    if (containsObject(type, table)) {
      diagnostics.error(
          vajram.location(),
          "The "
              + what
              + " of '"
              + vajram.name()
              + "' is an object, but '"
              + vajram.name()
              + "' is called from outside the process: objects cannot cross a process boundary");
    }
  }

  static boolean containsObject(TypeRef type, SymbolTable table) {
    ModelDef model = table.model(type.name());
    if (model != null && model.isObject()) {
      return true;
    }
    return type.typeArgs().stream().anyMatch(argument -> containsObject(argument, table));
  }
}
