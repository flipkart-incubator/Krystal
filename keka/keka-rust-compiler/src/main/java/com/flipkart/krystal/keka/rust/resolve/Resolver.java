package com.flipkart.krystal.keka.rust.resolve;

import com.flipkart.krystal.keka.rust.ast.Callers;
import com.flipkart.krystal.keka.rust.ast.Completion;
import com.flipkart.krystal.keka.rust.ast.ComputedFacet;
import com.flipkart.krystal.keka.rust.ast.DepInputResolver;
import com.flipkart.krystal.keka.rust.ast.Dependency;
import com.flipkart.krystal.keka.rust.ast.DependencyInvocation;
import com.flipkart.krystal.keka.rust.ast.Expr;
import com.flipkart.krystal.keka.rust.ast.Field;
import com.flipkart.krystal.keka.rust.ast.OutputBlock;
import com.flipkart.krystal.keka.rust.ast.SourceLocation;
import com.flipkart.krystal.keka.rust.ast.Statement;
import com.flipkart.krystal.keka.rust.ast.TypeRef;
import com.flipkart.krystal.keka.rust.ast.VajramAnnotation;
import com.flipkart.krystal.keka.rust.ast.VajramDef;
import com.flipkart.krystal.keka.rust.ast.VajramFile;
import com.flipkart.krystal.keka.rust.cli.RustCompilerMain.Target;
import com.flipkart.krystal.keka.rust.diag.Diagnostics;
import com.flipkart.krystal.keka.rust.system.SystemVajram;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Validates that every dependency invocation refers to a Vajram that actually exists in the
 * compilation, and honors named {@code callers} declarations.
 */
public final class Resolver {

  private Resolver() {}

  public static void validate(List<VajramFile> files, SymbolTable table, Diagnostics diagnostics) {
    validate(files, table, diagnostics, Target.NATIVE);
  }

  public static void validate(
      List<VajramFile> files, SymbolTable table, Diagnostics diagnostics, Target target) {
    AnnotationValidator.validate(files, table, diagnostics);
    UnionValidator.validate(table, diagnostics);
    ModelValidator.validate(files, table, diagnostics);
    KindValidator.validate(files, table, diagnostics);
    MethodValidator.validate(table, diagnostics);
    OwnershipValidator.validate(files, table, diagnostics);
    OperatorValidator.validate(files, table, diagnostics);
    ConditionalValidator.validate(files, table, diagnostics);
    ErrorValidator.validate(files, table, diagnostics);
    DomainValidator.validate(files, table, diagnostics);
    EffectValidator.validate(files, table, diagnostics);
    InlineCallValidator.validate(files, table, diagnostics);
    LambdaValidator.validate(files, table, diagnostics);
    for (VajramFile file : files) {
      VajramDef vajram = file.vajram();
      Map<String, Boolean> facetFanout = new HashMap<>();
      for (ComputedFacet facet : vajram.computedFacets()) {
        if (facet instanceof Field field) {
          checkFieldFanout(field, facetFanout, diagnostics);
          facetFanout.put(field.name(), field.fanout());
        } else if (facet instanceof Dependency dependency) {
          checkInvocation(file, dependency.invocation(), table, diagnostics, target);
          checkDependencyFanout(dependency, diagnostics);
          checkCallType(file, dependency, table, diagnostics);
          facetFanout.put(dependency.name(), dependency.fanout());
        }
      }
      if (vajram.outputBlock() instanceof OutputBlock.Delegate delegate) {
        checkInvocation(file, delegate.invocation(), table, diagnostics, target);
      }
      checkOutputGiven(vajram, diagnostics);
      checkInferredTypes(vajram, diagnostics);
      checkGeneratedTypes(file, table, diagnostics);
      if (checkOutputCompletionDeclared(vajram, diagnostics)) {
        checkCompletion(file, table, diagnostics);
        checkErrability(file, table, diagnostics);
      }
    }
  }

  /**
   * A vajram whose output is not {@code void} must give one: its output logic ends with the output
   * expression, or with an {@code err} statement.
   */
  private static void checkOutputGiven(VajramDef vajram, Diagnostics diagnostics) {
    if (!(vajram.outputBlock() instanceof OutputBlock.Logic logic)
        || "void".equals(vajram.outputType().name())
        || logic.body().yield() != null) {
      return;
    }
    List<Statement> statements = logic.body().statements();
    if (!statements.isEmpty() && statements.get(statements.size() - 1) instanceof Statement.Fail) {
      return;
    }
    diagnostics.error(
        vajram.location(),
        "Vajram '"
            + vajram.name()
            + "' returns '"
            + vajram.outputType().name()
            + "' but its output logic gives no value: end it with the output expression");
  }

  /**
   * A Vajram's declared output type is the only source of truth for when it completes (see {@link
   * SymbolTable#completionOf}) - so it must be at least as late as its body requires (its own
   * output block's {@code ~}/{@code ~~} marker, or the declared completion of any dependency or
   * delegate it calls): a {@code `now} Vajram cannot depend on a {@code ~}/{@code ~~} one, and a
   * {@code ~} Vajram cannot depend on a {@code ~~} one. Keka never blocks a thread to reconcile
   * this, so a mismatch is a compile error rather than something silently inferred/promoted.
   */
  private static void checkCompletion(VajramFile file, SymbolTable table, Diagnostics diagnostics) {
    Completion declared = table.completionOf(file);
    Completion required = table.inferredCompletion(file);
    if (required.compareTo(declared) > 0) {
      diagnostics.error(
          file.vajram().location(),
          "Vajram '"
              + file.vajram().name()
              + "' is declared "
              + describe(declared)
              + " but its output block, or a dependency/delegate it calls, completes "
              + describe(required)
              + " - a vajram cannot complete earlier than what it depends on; declare it as"
              + " ': "
              + file.vajram().outputType().name()
              + (required == Completion.LATER ? "~~" : "~")
              + "' instead");
    }
  }

  /**
   * A Vajram is errable iff it declares {@code out T?} or completes {@code ~}/{@code ~~} (see
   * {@link SymbolTable#isErrable}). A non-errable ({@code out T}) Vajram can't fail, so it can
   * neither fail ({@code err new ...;}) nor ignore the failure of an errable dependency: it must
   * declare that facet {@code T?} and handle it.
   */
  private static void checkErrability(VajramFile file, SymbolTable table, Diagnostics diagnostics) {
    VajramDef vajram = file.vajram();
    if (table.isErrable(file)) {
      return;
    }
    if (vajram.outputBlock() instanceof OutputBlock.Logic logic
        && logic.body().statements().stream().anyMatch(Statement.Fail.class::isInstance)) {
      diagnostics.error(
          vajram.location(),
          "Vajram '"
              + vajram.name()
              + "' is non-errable (': "
              + vajram.outputType().name()
              + "') so it cannot fail with 'err' - declare ': "
              + vajram.outputType().name()
              + "?' or make it async");
    }
    for (ComputedFacet facet : vajram.computedFacets()) {
      if (facet instanceof Dependency dependency
          && !handlesErrors(dependency.type())
          && table.isErrableCallee(file, dependency.invocation().vajramName())) {
        if (dependency.unnamed()) {
          diagnostics.error(
              dependency.location(),
              "The call to errable '"
                  + dependency.invocation().vajramName()
                  + "' from non-errable vajram '"
                  + vajram.name()
                  + "' cannot fail it - name the call ('x: T? = "
                  + dependency.invocation().vajramName()
                  + "(...);') and handle the error, or make '"
                  + vajram.name()
                  + "' errable");
          continue;
        }
        diagnostics.error(
            dependency.location(),
            "Dependency '"
                + dependency.name()
                + "' calls errable '"
                + dependency.invocation().vajramName()
                + "' from non-errable vajram '"
                + vajram.name()
                + "' - declare it as '"
                + dependency.name()
                + ": "
                + (isCall(dependency.type()) ? "Call<_, T?>" : dependency.type().name() + "?")
                + "' and handle the error, or make '"
                + vajram.name()
                + "' errable");
      }
    }
    if (vajram.outputBlock() instanceof OutputBlock.Delegate delegate
        && table.isErrableCallee(file, delegate.invocation().vajramName())) {
      diagnostics.error(
          delegate.invocation().location(),
          "Vajram '"
              + vajram.name()
              + "' delegates to errable '"
              + delegate.invocation().vajramName()
              + "' but is non-errable - declare ': "
              + vajram.outputType().name()
              + "?'");
    }
  }

  /** {@code T?}, or {@code Call<_, T?>}: the facet holds each response's error for the author. */
  private static boolean handlesErrors(TypeRef type) {
    return type.errable() || (isCall(type) && type.typeArgs().get(1).errable());
  }

  private static boolean isCall(TypeRef type) {
    return "Call".equals(type.name()) && type.typeArgs().size() == 2;
  }

  private static String describe(Completion completion) {
    return switch (completion) {
      case NOW -> "'now'";
      case SOON -> "soon ('~')";
      case LATER -> "later ('~~')";
    };
  }

  /**
   * A Vajram's output completion is {@code out T} (now), {@code T~} (soon) or {@code T~~} (later):
   * the number of {@code ~} is how long a caller may wait. {@code `now} is rejected; it is the
   * default. Returns whether the declaration is valid.
   */
  private static boolean checkOutputCompletionDeclared(VajramDef vajram, Diagnostics diagnostics) {
    if (!VajramAnnotation.has(vajram.outputAnnotations(), "now")) {
      return true;
    }
    TypeRef output = vajram.outputType();
    diagnostics.error(
        vajram.location(),
        "Vajram '"
            + vajram.name()
            + "' uses `now, which is no longer needed: ': "
            + output.name()
            + "' means now. Use ': "
            + output.name()
            + "~' for soon and ': "
            + output.name()
            + "~~' for later");
    return false;
  }

  private static void checkFieldFanout(
      Field field, Map<String, Boolean> facetFanout, Diagnostics diagnostics) {
    if (!field.fanout()) {
      return;
    }
    if (field.value() instanceof Expr.Array) {
      return;
    }
    if (field.value() instanceof Expr.VarUse varUse
        && Boolean.TRUE.equals(facetFanout.get(varUse.name()))) {
      return;
    }
    diagnostics.error(
        field.location(),
        "Fanout field '" + field.name() + "' requires an array or another fanout facet value");
  }

  /**
   * {@code Call<Req, Resp>} pairs a dependency's response with its request (one pair per call, or a
   * list of pairs with {@code Call<Req, Resp>...} on a fanout). The callee must be a generated
   * (non-system) vajram, and {@code Req} is {@code _} (inferred) or {@code callee#req}.
   */
  private static void checkCallType(
      VajramFile file, Dependency dependency, SymbolTable table, Diagnostics diagnostics) {
    TypeRef type = dependency.type();
    if (!"Call".equals(type.name())) {
      return;
    }
    String callee = dependency.invocation().vajramName();
    if (type.typeArgs().size() != 2) {
      diagnostics.error(dependency.location(), "'Call' takes two type arguments: Call<Req, Resp>");
    } else if (!type.typeArgs().get(0).name().equals("_")
        && !type.typeArgs().get(0).name().equals(callee + "#req")) {
      diagnostics.error(
          dependency.location(),
          "The request type of 'Call' for '" + callee + "' must be '_' or '" + callee + "#req'");
    }
    if (table.lookup(callee) == null) {
      diagnostics.error(
          dependency.location(),
          "'Call<...>' needs a request type, which system vajram '" + callee + "' doesn't have");
    }
  }

  /** {@code _} (an inferred type) is only allowed as the request type of a {@code Call}. */
  private static void checkInferredTypes(VajramDef vajram, Diagnostics diagnostics) {
    checkNoInferred(vajram.outputType(), vajram, diagnostics);
    vajram.inputs().forEach(input -> checkNoInferred(input.type(), vajram, diagnostics));
    vajram
        .injections()
        .forEach(injection -> checkNoInferred(injection.type(), vajram, diagnostics));
    for (ComputedFacet facet : vajram.computedFacets()) {
      TypeRef type = facet instanceof Field field ? field.type() : ((Dependency) facet).type();
      if ("Call".equals(type.name()) && type.typeArgs().size() == 2) {
        checkNoInferred(type.typeArgs().get(1), vajram, diagnostics);
      } else {
        checkNoInferred(type, vajram, diagnostics);
      }
    }
  }

  private static void checkNoInferred(TypeRef type, VajramDef vajram, Diagnostics diagnostics) {
    if (type.name().equals("_")) {
      diagnostics.error(
          vajram.location(),
          "'_' can only be used as the request type of 'Call<_, T>' in vajram '"
              + vajram.name()
              + "'");
    }
    type.typeArgs().forEach(arg -> checkNoInferred(arg, vajram, diagnostics));
  }

  private static void checkDependencyFanout(Dependency dependency, Diagnostics diagnostics) {
    boolean invocationFanout =
        dependency.invocation().fanout()
            || dependency.invocation().resolvers().stream().anyMatch(DepInputResolver::fanout);
    if (dependency.fanout() != invocationFanout) {
      diagnostics.error(
          dependency.location(),
          "Fanout dependency '"
              + dependency.name()
              + "' must have matching declaration and invocation/resolver cardinality");
    }
  }

  private static void checkInvocation(
      VajramFile caller,
      DependencyInvocation invocation,
      SymbolTable table,
      Diagnostics diagnostics,
      Target target) {
    VajramFile callee = table.lookup(invocation.vajramName());
    if (callee == null) {
      var systemVajram = SystemVajram.lookup(invocation.vajramName(), caller.imports());
      if (systemVajram.isPresent()) {
        if (!systemVajram.get().supports(target)) {
          diagnostics.error(
              invocation.location(),
              "System Vajram '"
                  + invocation.vajramName()
                  + "' is not supported for the wasm target: "
                  + systemVajram.get().unsupportedTargetReason());
        }
        return;
      }
      diagnostics.error(
          invocation.location(),
          "Vajram '" + invocation.vajramName() + "' is not defined in this compilation");
      return;
    }
    if (InlineCallValidator.bindsByPosition(callee)) {
      diagnostics.error(
          invocation.location(),
          "'"
              + callee.vajram().name()
              + "' binds its inputs by position (they are separated by ','), and cannot be called as"
              + " a dependency or delegated to yet: call it inline, inside an expression");
    }
    java.util.Set<String> given = new java.util.HashSet<>();
    for (var resolver : invocation.resolvers()) {
      for (String input : resolver.targetInputs()) {
        if (callee.vajram().inputs().stream().noneMatch(decl -> decl.name().equals(input))) {
          diagnostics.error(
              invocation.location(),
              "'" + callee.vajram().name() + "' has no input '" + input + "'");
        } else if (!given.add(input)) {
          diagnostics.error(
              invocation.location(),
              "Input '" + input + "' of '" + callee.vajram().name() + "' is given twice");
        }
      }
    }
    checkCallerPermitted(caller, callee, invocation.location(), diagnostics);
  }

  static void checkCallerPermitted(
      VajramFile caller, VajramFile callee, SourceLocation location, Diagnostics diagnostics) {
    if (callee.vajram().callers() instanceof Callers.Named named
        && named.callers().stream()
            .noneMatch(entry -> entry.name().equals(caller.vajram().name()))) {
      diagnostics.error(
          location,
          "Vajram '"
              + callee.vajram().name()
              + "' does not permit being depended on by '"
              + caller.vajram().name()
              + "' (callers: "
              + named.callers().stream().map(Callers.Caller::name).toList()
              + ")");
      return;
    }
    if (callee.vajram().callers() instanceof Callers.Public
        || callee.vajram().callers() instanceof Callers.Named) {
      return;
    }
    // A level; without `permit`, a vajram is module.
    String level =
        callee.vajram().callers() instanceof Callers.Level declared
            ? declared.level()
            : Callers.Level.MODULE;
    boolean permitted =
        switch (level) {
          case Callers.Level.PRIVATE -> caller.sourcePath().equals(callee.sourcePath());
          case Callers.Level.PACKAGE -> caller.packageSegments().equals(callee.packageSegments());
          default -> true; // module: every vajram in this compilation unit
        };
    if (!permitted) {
      diagnostics.error(
          location,
          "Vajram '"
              + callee.vajram().name()
              + "' can only be called "
              + (level.equals(Callers.Level.PRIVATE)
                  ? "from its own file"
                  : "from package '" + String.join(".", callee.packageSegments()) + "'")
              + (callee.vajram().callers() == null
                  ? " (no 'permit' means module)"
                  : " (permit " + level + ")")
              + ", not from '"
              + caller.vajram().name()
              + "'");
    }
  }

  /**
   * Checks every declared type that names a generated type: {@code vajram#req} / {@code
   * vajram#batch} need {@code vajram} to be defined in source and to permit this vajram as a
   * caller, and {@code #batch} (in either form) needs the vajram to have a {@code `batched} input.
   * A bare {@code #name} refers to this vajram itself.
   */
  private static void checkGeneratedTypes(
      VajramFile file, SymbolTable table, Diagnostics diagnostics) {
    VajramDef vajram = file.vajram();
    checkGeneratedType(file, vajram.outputType(), vajram.location(), table, diagnostics);
    vajram
        .inputs()
        .forEach(
            input -> checkGeneratedType(file, input.type(), vajram.location(), table, diagnostics));
    vajram
        .injections()
        .forEach(
            injection ->
                checkGeneratedType(file, injection.type(), vajram.location(), table, diagnostics));
    for (ComputedFacet facet : vajram.computedFacets()) {
      if (facet instanceof Field field) {
        checkGeneratedType(file, field.type(), field.location(), table, diagnostics);
      } else if (facet instanceof Dependency dependency) {
        checkGeneratedType(file, dependency.type(), dependency.location(), table, diagnostics);
      }
    }
  }

  private static void checkGeneratedType(
      VajramFile file,
      TypeRef type,
      SourceLocation location,
      SymbolTable table,
      Diagnostics diagnostics) {
    String name = type.name();
    int hash = name.indexOf('#');
    if (hash > 0) {
      String vajramName = name.substring(0, hash);
      String generated = name.substring(hash + 1);
      VajramFile target = table.lookup(vajramName);
      if (generated.equals("batch")) {
        // A batch is an implementation detail of its vajram: only code inside it can name it.
        if (!vajramName.equals(file.vajram().name())) {
          diagnostics.error(
              location,
              "'"
                  + name
                  + "' is internal to '"
                  + vajramName
                  + "' and can't be used from outside it");
        } else {
          requireBatchedInput(file, generated, location, diagnostics);
        }
      } else if (target == null) {
        diagnostics.error(
            location,
            "'" + name + "' needs vajram '" + vajramName + "' to be defined in this compilation");
      } else {
        checkCallerPermitted(file, target, location, diagnostics);
      }
    } else if (type.grouperType()) {
      requireBatchedInput(file, name, location, diagnostics);
    }
    type.typeArgs().forEach(arg -> checkGeneratedType(file, arg, location, table, diagnostics));
  }

  private static void requireBatchedInput(
      VajramFile target, String generated, SourceLocation location, Diagnostics diagnostics) {
    if (generated.equals("batch")
        && target.vajram().inputs().stream()
            .noneMatch(input -> VajramAnnotation.has(input.annotations(), "batched"))) {
      diagnostics.error(
          location,
          "'"
              + target.vajram().name()
              + "#batch' needs at least one input annotated with `batched in vajram '"
              + target.vajram().name()
              + "'");
    }
  }
}
