package com.flipkart.krystal.keka.rust.resolve;

import com.flipkart.krystal.keka.rust.ast.Completion;
import com.flipkart.krystal.keka.rust.ast.ComputedFacet;
import com.flipkart.krystal.keka.rust.ast.Dependency;
import com.flipkart.krystal.keka.rust.ast.Expr;
import com.flipkart.krystal.keka.rust.ast.Field;
import com.flipkart.krystal.keka.rust.ast.InputDecl;
import com.flipkart.krystal.keka.rust.ast.OutputBlock;
import com.flipkart.krystal.keka.rust.ast.SourceLocation;
import com.flipkart.krystal.keka.rust.ast.TypeRef;
import com.flipkart.krystal.keka.rust.ast.VajramAnnotation;
import com.flipkart.krystal.keka.rust.ast.VajramFile;
import com.flipkart.krystal.keka.rust.diag.Diagnostics;
import com.flipkart.krystal.keka.rust.system.MathFunction;
import com.flipkart.krystal.keka.rust.system.SystemVajram;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Checks calls to vajrams from logic blocks (see "Calling vajrams from logic blocks" in the spec):
 * a bare {@code f(...)} always calls a vajram, which must be {@code `now}, have no effect, permit
 * the caller, and be called the way it binds its inputs (by name, or by position with {@code
 * `bindInputsBy(POS)}). Cycles of such calls are rejected.
 */
final class InlineCallValidator {

  static final String BIND_INPUTS_BY = "bindInputsBy";

  private InlineCallValidator() {}

  static void validate(List<VajramFile> files, SymbolTable table, Diagnostics diagnostics) {
    Map<String, Set<String>> calls = new LinkedHashMap<>();
    Map<String, SourceLocation> callSites = new HashMap<>();
    // Method chains after an accessor (`x.f()`) are not bare calls; the walker visits them too.
    Set<Expr.FuncChain> methodChains =
        java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    for (VajramFile file : files) {
      ExprTypes types = new ExprTypes(table, file);
      Set<String> callees = new LinkedHashSet<>();
      checkBindingDeclaration(file, diagnostics);
      java.util.function.BiConsumer<Expr, SourceLocation> check =
          (expr, location) ->
              check(expr, file, table, types, location, diagnostics, callees, methodChains);
      for (ComputedFacet facet : file.vajram().computedFacets()) {
        if (facet instanceof Field field) {
          ExprWalker.walk(field.value(), expr -> check.accept(expr, field.location()));
        } else if (facet instanceof Dependency dependency) {
          ExprWalker.walk(
              dependency.invocation(), expr -> check.accept(expr, dependency.location()));
        }
      }
      SourceLocation location = file.vajram().location();
      if (file.vajram().outputBlock() instanceof OutputBlock.Logic logic) {
        ExprWalker.walk(logic.body(), expr -> check.accept(expr, location));
      } else if (file.vajram().outputBlock() instanceof OutputBlock.Delegate delegate) {
        ExprWalker.walk(delegate.invocation(), expr -> check.accept(expr, location));
      }
      calls.put(file.vajram().name(), callees);
      callSites.put(file.vajram().name(), file.vajram().location());
    }
    rejectCycles(calls, callSites, diagnostics);
  }

  private static void check(
      Expr expr,
      VajramFile file,
      SymbolTable table,
      ExprTypes types,
      SourceLocation location,
      Diagnostics diagnostics,
      Set<String> callees,
      Set<Expr.FuncChain> methodChains) {
    if (expr instanceof Expr.ChainedCall chained) {
      methodChains.add(chained.call());
      chained
          .call()
          .calls()
          .forEach(call -> rejectNamedMethodArguments(call, location, diagnostics));
      return;
    }
    if (!(expr instanceof Expr.FuncChain chain) || methodChains.contains(chain)) {
      return;
    }
    for (int i = 1; i < chain.calls().size(); i++) {
      rejectNamedMethodArguments(chain.calls().get(i), location, diagnostics);
    }
    Expr.Call call = chain.calls().get(0);
    if (call.isNew() || call.isSpecial()) {
      return;
    }
    var math = MathFunction.lookup(call.name(), file.imports());
    if (math.isPresent()) {
      checkMathCall(math.get(), call, types, location, diagnostics);
      return;
    }
    VajramFile callee = table.lookup(call.name());
    if (callee == null) {
      diagnostics.error(
          location,
          SystemVajram.lookup(call.name(), file.imports()).isPresent()
              ? "'" + call.name() + "' can only be called as a dependency, not from a logic block"
              : "'"
                  + call.name()
                  + "' is not a vajram: a bare call always calls a vajram. Call code in the target"
                  + " language as a method, x."
                  + call.name()
                  + "(...)");
      return;
    }
    callees.add(callee.vajram().name());
    String name = callee.vajram().name();
    if (table.completionOf(callee) != Completion.NOW) {
      diagnostics.error(
          location,
          "'"
              + name
              + "' is not now (it is declared ~ or ~~), so it cannot be called from a logic block, which never waits");
    }
    if (EffectValidator.hasEffect(callee, table)) {
      diagnostics.error(
          location,
          "'"
              + name
              + "' has an effect, so it cannot be called from a logic block: effects stay in the"
              + " facet graph");
    }
    Resolver.checkCallerPermitted(file, callee, location, diagnostics);
    checkArguments(call, callee, location, diagnostics);
  }

  private static void checkArguments(
      Expr.Call call, VajramFile callee, SourceLocation location, Diagnostics diagnostics) {
    List<InputDecl> inputs = callee.vajram().inputs();
    String name = callee.vajram().name();
    if (bindsByPosition(callee)) {
      if (call.named()) {
        diagnostics.error(
            location,
            "'"
                + name
                + "' binds its inputs by position (they are separated by ','): call it as "
                + name
                + "(a, b, ...)");
      } else if (call.args().size() != inputs.size()) {
        diagnostics.error(
            location,
            "'"
                + name
                + "' takes "
                + inputs.size()
                + " argument(s), but the call passes "
                + call.args().size());
      }
      return;
    }
    if (!call.named() && !call.args().isEmpty()) {
      diagnostics.error(
          location,
          "'" + name + "' binds its inputs by name: call it as " + name + "(input = value; ...)");
      return;
    }
    Set<String> given = new HashSet<>();
    for (String argument : call.argNames()) {
      if (inputs.stream().noneMatch(input -> input.name().equals(argument))) {
        diagnostics.error(location, "'" + name + "' has no input '" + argument + "'");
      } else if (!given.add(argument)) {
        diagnostics.error(location, "Input '" + argument + "' of '" + name + "' is given twice");
      }
    }
    for (InputDecl input : inputs) {
      if (!given.contains(input.name())) {
        diagnostics.error(
            location, "The call to '" + name + "' does not give input '" + input.name() + "'");
      }
    }
  }

  private static void checkMathCall(
      MathFunction function,
      Expr.Call call,
      ExprTypes types,
      SourceLocation location,
      Diagnostics diagnostics) {
    String name = function.functionName();
    if (call.named() || call.args().size() != function.arity()) {
      diagnostics.error(
          location,
          "'"
              + name
              + "' takes "
              + function.arity()
              + " argument(s) by position: "
              + (function.arity() == 1 ? name + "(x)" : name + "(a, b)"));
      return;
    }
    if (function == MathFunction.ROUND) {
      TypeRef type = types.typeOf(call.args().get(0));
      if (type != null && (!ExprTypes.isFloat(type) || type.errable())) {
        diagnostics.error(location, "'round' rounds a float, not '" + type.name() + "'");
      }
      return;
    }
    @SuppressWarnings("nullness")
    TypeRef[] operands =
        types.operandTypes(new Expr.BinaryOp(call.args().get(0), name, call.args().get(1)));
    if (operands[0] != null && operands[1] != null) {
      if (!ExprTypes.sameType(operands[0], operands[1])) {
        diagnostics.error(
            location,
            "'"
                + name
                + "' needs two numbers of the same type, but got '"
                + operands[0].name()
                + "' and '"
                + operands[1].name()
                + "'");
      } else if (!ExprTypes.isNumeric(operands[0]) || operands[0].errable()) {
        diagnostics.error(
            location, "'" + name + "' needs numbers, not '" + operands[0].name() + "'");
      }
    }
  }

  private static void rejectNamedMethodArguments(
      Expr.Call call, SourceLocation location, Diagnostics diagnostics) {
    if (call.named()) {
      diagnostics.error(
          location,
          "Named arguments are only for vajram calls; method '"
              + call.name()
              + "' takes its arguments by position");
    }
  }

  /** {@code `bindInputsBy(POS)}: callers pass arguments by position. The default is by name. */
  static boolean bindsByPosition(VajramFile file) {
    return bindingOf(file).equals("POS");
  }

  private static String bindingOf(VajramFile file) {
    for (VajramAnnotation annotation : file.vajram().annotations()) {
      if (annotation.name().equals(BIND_INPUTS_BY)) {
        for (VajramAnnotation.Argument argument : annotation.arguments()) {
          if (argument.value() instanceof Expr.VarUse use) {
            return use.name();
          }
        }
        return "";
      }
    }
    return "NAME";
  }

  private static void checkBindingDeclaration(VajramFile file, Diagnostics diagnostics) {
    String binding = bindingOf(file);
    if (!binding.equals("POS") && !binding.equals("NAME")) {
      diagnostics.error(
          file.vajram().location(),
          "`bindInputsBy takes POS or NAME, e.g. `bindInputsBy(POS) on vajram '"
              + file.vajram().name()
              + "'");
    }
  }

  private static void rejectCycles(
      Map<String, Set<String>> calls,
      Map<String, SourceLocation> callSites,
      Diagnostics diagnostics) {
    Set<String> reported = new HashSet<>();
    for (String start : calls.keySet()) {
      List<String> path = new ArrayList<>();
      findCycle(start, calls, path, new HashSet<>(), callSites, reported, diagnostics);
    }
  }

  private static void findCycle(
      String vajram,
      Map<String, Set<String>> calls,
      List<String> path,
      Set<String> done,
      Map<String, SourceLocation> callSites,
      Set<String> reported,
      Diagnostics diagnostics) {
    int at = path.indexOf(vajram);
    if (at >= 0) {
      List<String> cycle = new ArrayList<>(path.subList(at, path.size()));
      if (reported.add(String.join(",", new java.util.TreeSet<>(cycle)))) {
        cycle.add(vajram);
        diagnostics.error(
            callSites.get(vajram),
            "Calls from logic blocks cannot be recursive: " + String.join(" -> ", cycle));
      }
      return;
    }
    if (!done.add(vajram)) {
      return;
    }
    path.add(vajram);
    for (String next : calls.getOrDefault(vajram, Set.of())) {
      findCycle(next, calls, path, done, callSites, reported, diagnostics);
    }
    path.remove(path.size() - 1);
  }
}
