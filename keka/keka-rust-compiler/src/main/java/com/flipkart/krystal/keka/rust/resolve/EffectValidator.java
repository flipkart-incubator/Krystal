package com.flipkart.krystal.keka.rust.resolve;

import com.flipkart.krystal.keka.rust.ast.Callers;
import com.flipkart.krystal.keka.rust.ast.ComputedFacet;
import com.flipkart.krystal.keka.rust.ast.Dependency;
import com.flipkart.krystal.keka.rust.ast.DependencyInvocation;
import com.flipkart.krystal.keka.rust.ast.InjectionDecl;
import com.flipkart.krystal.keka.rust.ast.InputDecl;
import com.flipkart.krystal.keka.rust.ast.ModelDef;
import com.flipkart.krystal.keka.rust.ast.OutputBlock;
import com.flipkart.krystal.keka.rust.ast.VajramAnnotation;
import com.flipkart.krystal.keka.rust.ast.VajramDef;
import com.flipkart.krystal.keka.rust.ast.VajramFile;
import com.flipkart.krystal.keka.rust.diag.Diagnostics;
import com.flipkart.krystal.keka.rust.system.SystemVajram;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Checks effects (see "Effects" in the language spec). Every vajram is pure ({@code `pure}), reads
 * (the default), or has an effect ({@code *vajram}). An effect is inferred from a mutable input, a
 * consumed {@code `own} input, or a dependency with an effect outside the caller - and must be
 * written {@code *vajram} on a {@code public} vajram whose effect comes from a dependency.
 */
public final class EffectValidator {

  static final String PURE = "pure";
  static final String IDEMPOTENT = "idempotent";

  private final SymbolTable table;
  private final Diagnostics diagnostics;
  private final Map<String, Boolean> externalEffects = new HashMap<>();

  private EffectValidator(SymbolTable table, Diagnostics diagnostics) {
    this.table = table;
    this.diagnostics = diagnostics;
  }

  static void validate(List<VajramFile> files, SymbolTable table, Diagnostics diagnostics) {
    EffectValidator validator = new EffectValidator(table, diagnostics);
    files.forEach(validator::validate);
  }

  private void validate(VajramFile file) {
    VajramDef vajram = file.vajram();
    boolean pure = VajramAnnotation.has(vajram.annotations(), PURE);
    boolean idempotent = VajramAnnotation.has(vajram.annotations(), IDEMPOTENT);
    List<String> effectfulDependencies = effectfulDependencies(file);
    boolean effect =
        vajram.declaresEffect()
            || hasMutableInput(vajram)
            || consumesOwnInput(vajram)
            || !effectfulDependencies.isEmpty();

    if (vajram.callers() instanceof Callers.Public
        && !vajram.declaresEffect()
        && !effectfulDependencies.isEmpty()) {
      diagnostics.error(
          vajram.location(),
          "Public vajram '"
              + vajram.name()
              + "' has an effect through "
              + quoted(effectfulDependencies)
              + ": declare it '*vj "
              + vajram.name()
              + "' so that callers in other compilation units can see it");
    }
    if (pure) {
      checkPure(file, effect);
    }
    if (idempotent) {
      if (!effect) {
        diagnostics.error(
            vajram.location(),
            "`idempotent applies only to a vajram with an effect, and '"
                + vajram.name()
                + "' has none");
      } else if (hasMutableInput(vajram)) {
        diagnostics.error(
            vajram.location(),
            "'"
                + vajram.name()
                + "' takes a mutable input, so it cannot be `idempotent: mutation is never"
                + " idempotent");
      } else {
        List<String> nonIdempotent = new ArrayList<>();
        for (String dependency : effectfulDependencies) {
          VajramFile callee = table.lookup(dependency);
          if (callee != null && !VajramAnnotation.has(callee.vajram().annotations(), IDEMPOTENT)) {
            nonIdempotent.add(dependency);
          }
        }
        if (!nonIdempotent.isEmpty()) {
          diagnostics.error(
              vajram.location(),
              "'"
                  + vajram.name()
                  + "' is declared `idempotent but depends on "
                  + quoted(nonIdempotent)
                  + ", whose effect is not");
        }
      }
    }
  }

  /** A pure vajram has no effect, calls only pure vajrams, and injects only value models. */
  private void checkPure(VajramFile file, boolean effect) {
    VajramDef vajram = file.vajram();
    if (effect) {
      diagnostics.error(
          vajram.location(), "`pure vajram '" + vajram.name() + "' cannot have an effect");
    }
    for (DependencyInvocation invocation : invocations(vajram)) {
      if (!isPure(file, invocation.vajramName())) {
        diagnostics.error(
            invocation.location(),
            "`pure vajram '"
                + vajram.name()
                + "' calls '"
                + invocation.vajramName()
                + "', which is not `pure");
      }
    }
    for (InjectionDecl injection : vajram.injections()) {
      ModelDef model = table.model(injection.type().name());
      if (model == null || model.isObject()) {
        diagnostics.error(
            vajram.location(),
            "`pure vajram '"
                + vajram.name()
                + "' injects '"
                + injection.name()
                + "': a pure vajram may inject only value models, since injected objects are how"
                + " reads enter a vajram");
      }
    }
  }

  private boolean isPure(VajramFile caller, String callee) {
    VajramFile file = table.lookup(callee);
    if (file != null) {
      return VajramAnnotation.has(file.vajram().annotations(), PURE);
    }
    return SystemVajram.lookup(callee, caller.imports()).map(SystemVajram::isPure).orElse(false);
  }

  /** The dependencies through which this vajram has an effect outside its own scope. */
  private List<String> effectfulDependencies(VajramFile file) {
    List<String> result = new ArrayList<>();
    for (DependencyInvocation invocation : invocations(file.vajram())) {
      if (hasExternalEffect(invocation.vajramName(), new HashSet<>())
          && !result.contains(invocation.vajramName())) {
        result.add(invocation.vajramName());
      }
    }
    return result;
  }

  /**
   * Whether a vajram has an effect beyond its write borrows: a declared {@code *vajram}, consuming
   * an {@code `own} input, or a dependency that does. A callee whose only effect is writing a value
   * it has a write borrow of changes the caller's data - an effect for the caller only if that data
   * is itself borrowed, which the caller's own mutable input already shows.
   */
  private boolean hasExternalEffect(String vajramName, Set<String> visiting) {
    Boolean known = externalEffects.get(vajramName);
    if (known != null) {
      return known;
    }
    VajramFile file = table.lookup(vajramName);
    if (file == null || !visiting.add(vajramName)) {
      return false; // system vajrams have no effect; a cycle adds nothing
    }
    VajramDef vajram = file.vajram();
    boolean result = vajram.declaresEffect() || consumesOwnInput(vajram);
    for (DependencyInvocation invocation : invocations(vajram)) {
      result |= hasExternalEffect(invocation.vajramName(), visiting);
    }
    visiting.remove(vajramName);
    externalEffects.put(vajramName, result);
    return result;
  }

  private static List<DependencyInvocation> invocations(VajramDef vajram) {
    List<DependencyInvocation> result = new ArrayList<>();
    for (ComputedFacet facet : vajram.computedFacets()) {
      if (facet instanceof Dependency dependency) {
        result.add(dependency.invocation());
      }
    }
    if (vajram.outputBlock() instanceof OutputBlock.Delegate delegate) {
      result.add(delegate.invocation());
    }
    return result;
  }

  private static boolean hasMutableInput(VajramDef vajram) {
    return vajram.inputs().stream().anyMatch(input -> input.type().mutable());
  }

  private boolean consumesOwnInput(VajramDef vajram) {
    for (InputDecl input : vajram.inputs()) {
      ModelDef model = table.model(input.type().name());
      if (model != null
          && model.isObject()
          && VajramAnnotation.has(input.annotations(), ModelDef.OWN)) {
        return true;
      }
    }
    return false;
  }

  /** Whether a vajram has an effect, by declaration or inference. */
  public static boolean hasEffect(VajramFile file, SymbolTable table) {
    EffectValidator validator = new EffectValidator(table, new Diagnostics());
    VajramDef vajram = file.vajram();
    return vajram.declaresEffect()
        || hasMutableInput(vajram)
        || validator.consumesOwnInput(vajram)
        || !validator.effectfulDependencies(file).isEmpty();
  }

  private static String quoted(List<String> names) {
    List<String> quoted = new ArrayList<>();
    names.forEach(name -> quoted.add("'" + name + "'"));
    return String.join(", ", quoted);
  }
}
