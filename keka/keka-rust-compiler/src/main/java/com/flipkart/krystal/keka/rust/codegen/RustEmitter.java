package com.flipkart.krystal.keka.rust.codegen;

import com.flipkart.krystal.keka.rust.ast.Completion;
import com.flipkart.krystal.keka.rust.ast.ComputedFacet;
import com.flipkart.krystal.keka.rust.ast.DepInputResolver;
import com.flipkart.krystal.keka.rust.ast.Dependency;
import com.flipkart.krystal.keka.rust.ast.DependencyInvocation;
import com.flipkart.krystal.keka.rust.ast.Expr;
import com.flipkart.krystal.keka.rust.ast.Field;
import com.flipkart.krystal.keka.rust.ast.InjectionDecl;
import com.flipkart.krystal.keka.rust.ast.InputDecl;
import com.flipkart.krystal.keka.rust.ast.LogicBlock;
import com.flipkart.krystal.keka.rust.ast.ModelFile;
import com.flipkart.krystal.keka.rust.ast.OutputBlock;
import com.flipkart.krystal.keka.rust.ast.Statement;
import com.flipkart.krystal.keka.rust.ast.TypeRef;
import com.flipkart.krystal.keka.rust.ast.VajramAnnotation;
import com.flipkart.krystal.keka.rust.ast.VajramDef;
import com.flipkart.krystal.keka.rust.ast.VajramFile;
import com.flipkart.krystal.keka.rust.cli.RustCompilerMain.Target;
import com.flipkart.krystal.keka.rust.resolve.ExprTypes;
import com.flipkart.krystal.keka.rust.resolve.SymbolTable;
import com.flipkart.krystal.keka.rust.system.SystemVajram;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * Emits one Rust source module per Keka source file. Each Vajram has an inputs struct, an optional
 * deps (injections) struct, and a {@code pub async fn call(Vec<...>)} entry point. Dependency
 * invocations always call other generated modules with a batch of input objects.
 *
 * <p><b>Memory model:</b> every Vajram call is handed an output arena ({@code arena: &'a
 * keka_rt::Arena}) by its caller. A facet (field or dependency) without the {@code `local}
 * annotation is allocated into that same arena, so it survives past this Vajram's own return - a
 * borrowed {@code &'a T}, cascading zero-copy all the way up a call chain until something is
 * finally consumed without escaping further. A {@code `local}-annotated facet is a plain owned Rust
 * value instead: no arena, no refcounting, just freed by ordinary scope/drop when {@code call}
 * returns. DI singletons ({@code AppContext}/{@code Injector}/{@code Provider}) stay {@code
 * Rc}-based throughout - they are process/request-scoped, not per-call memory.
 */
public final class RustEmitter {

  private final SymbolTable symbolTable;
  private final Target target;
  private VajramFile currentFile;

  /** Whether the Vajram being emitted yields one {@code Result} per input. */
  private boolean currentErrable;

  /** Static types of the current vajram's expressions. */
  private ExprTypes currentTypes;

  /**
   * Whether a field's value can fail per element by itself: integer {@code +}, {@code sub} and
   * {@code mul} fail the element on overflow, so the field holds a {@code Result} per input.
   */
  private boolean canFailPerElement(ComputedFacet facet) {
    if (!(facet instanceof Field field)) {
      return false;
    }
    boolean[] found = {false};
    walkExprs(
        field.value(),
        expr -> {
          if (expr instanceof Expr.If conditional && conditionalThrows(conditional)) {
            found[0] = true; // an `err` statement in a block fails the element
          }
          if (expr instanceof Expr.BinaryOp binary
              && (binary.operator().equals("+")
                  || binary.operator().equals("-")
                  || binary.operator().equals("*"))
              && ExprTypes.isInteger(currentTypes.operandType(binary))) {
            found[0] = true;
          }
        });
    return found[0];
  }

  private static void walkExprs(Expr expr, java.util.function.Consumer<Expr> visitor) {
    visitor.accept(expr);
    if (expr instanceof Expr.BinaryOp binary) {
      walkExprs(binary.left(), visitor);
      walkExprs(binary.right(), visitor);
    } else if (expr instanceof Expr.Not not) {
      walkExprs(not.operand(), visitor);
    } else if (expr instanceof Expr.Neg neg) {
      walkExprs(neg.operand(), visitor);
    } else if (expr instanceof Expr.Lambda lambda) {
      List<Expr> parts = new ArrayList<>();
      addBlockParts(lambda.body(), parts);
      parts.forEach(part -> walkExprs(part, visitor));
    } else if (expr instanceof Expr.Array array) {
      array.elements().forEach(element -> walkExprs(element, visitor));
    } else if (expr instanceof Expr.MemberAccess access) {
      walkExprs(access.target(), visitor);
    } else if (expr instanceof Expr.ChainedCall chained) {
      walkExprs(chained.target(), visitor);
      chained.call().calls().forEach(call -> call.args().forEach(a -> walkExprs(a, visitor)));
    } else if (expr instanceof Expr.FuncChain chain) {
      chain.calls().forEach(call -> call.args().forEach(a -> walkExprs(a, visitor)));
    } else if (expr instanceof Expr.Call call) {
      call.args().forEach(a -> walkExprs(a, visitor));
    } else if (expr instanceof Expr.NewModel newModel) {
      newModel.arguments().forEach(argument -> walkExprs(argument.value(), visitor));
    } else if (expr instanceof Expr.If conditional) {
      conditionalParts(conditional).forEach(part -> walkExprs(part, visitor));
    } else if (expr instanceof Expr.IsTest test) {
      walkExprs(test.subject(), visitor);
    }
  }

  /**
   * Facets of the current Vajram whose batch vector holds a {@code Result} per input <i>and</i>
   * whose failure should auto-propagate: a consumer of such a facet fails (for just that input)
   * whenever the facet failed for that input, rather than seeing the {@code Result} itself. A facet
   * declared {@code T?} is "handled" by the author, so it is not propagating.
   */
  private Set<String> propagating = Set.of();

  public RustEmitter(SymbolTable symbolTable) {
    this(symbolTable, Target.NATIVE);
  }

  public RustEmitter(SymbolTable symbolTable, Target target) {
    this.symbolTable = symbolTable;
    this.target = target;
  }

  public String emit(List<VajramFile> files) {
    return emit(files.get(0).sourcePath(), files, List.of());
  }

  /**
   * One module for one source file: the models it declares, then a submodule per vajram. Every
   * module imports the models declared in other source files (model names are unique across the
   * compilation), so any vajram can use any model.
   */
  public String emit(Path sourcePath, List<VajramFile> files, List<ModelFile> models) {
    RustWriter w = new RustWriter();
    w.line("// Generated by keka-rust-compiler from " + sourcePath.getFileName());
    w.line("#![allow(unused)]");
    w.line("use crate::keka_rt::{Arena, Call, Errable, ErrableBatch, VajramError};");
    w.line("use crate::keka_rt::lang_errors::*;");
    w.line("use futures::future::FutureExt;");
    w.line("use std::rc::Rc;");
    emitModelImports(w, sourcePath);
    for (ModelFile model : models) {
      w.blank();
      ModelEmitter.emitModel(w, model.model(), symbolTable);
    }
    for (VajramFile file : files) {
      w.blank();
      w.openBlock("pub mod " + Naming.toSnakeCase(file.vajram().name()));
      w.line("use super::*;");
      w.blank();
      emit(file, w);
      w.closeBlock();
    }
    return w.toString();
  }

  private void emitModelImports(RustWriter w, Path sourcePath) {
    Map<String, List<String>> modelsByModule = new java.util.TreeMap<>();
    for (ModelFile other : symbolTable.models()) {
      if (other.sourcePath().equals(sourcePath)) {
        continue;
      }
      String module =
          "crate::"
              + other.packageSegments().stream()
                  .map(Naming::toSnakeCase)
                  .collect(Collectors.joining("::"))
              + "::"
              + Naming.sourceModuleName(other.sourcePath());
      modelsByModule
          .computeIfAbsent(module, key -> new ArrayList<>())
          .add(Naming.rustModelName(other.model().name()));
    }
    modelsByModule.forEach(
        (module, names) -> w.line("use " + module + "::{" + String.join(", ", names) + "};"));
  }

  private void emit(VajramFile file, RustWriter w) {
    currentFile = file;
    VajramDef vajram = file.vajram();
    String typeName = Naming.capitalize(vajram.name());
    Set<String> inputNames =
        vajram.inputs().stream().map(InputDecl::name).collect(Collectors.toSet());
    Set<String> injectionNames =
        vajram.injections().stream().map(InjectionDecl::name).collect(Collectors.toSet());
    Map<String, String> boundaryTypeNames = new HashMap<>();
    vajram.inputs().forEach(input -> boundaryTypeNames.put(input.name(), input.type().name()));
    vajram
        .injections()
        .forEach(injection -> boundaryTypeNames.put(injection.name(), injection.type().name()));
    Set<String> fieldNames =
        vajram.computedFacets().stream()
            .filter(Field.class::isInstance)
            .map(Field.class::cast)
            .map(Field::name)
            .collect(Collectors.toSet());
    Set<String> dependencyNames =
        vajram.computedFacets().stream()
            .filter(Dependency.class::isInstance)
            .map(Dependency.class::cast)
            .map(Dependency::name)
            .collect(Collectors.toSet());
    Set<String> facetNames = new LinkedHashSet<>(fieldNames);
    facetNames.addAll(dependencyNames);
    Set<String> localFacetNames =
        vajram.computedFacets().stream()
            .filter(RustEmitter::isLocal)
            .map(RustEmitter::facetName)
            .collect(Collectors.toSet());
    Set<String> arenaFacetNames = new LinkedHashSet<>(facetNames);
    arenaFacetNames.removeAll(localFacetNames);
    Set<String> stringFacetNames =
        vajram.computedFacets().stream()
            .filter(RustEmitter::isPlainStringFacet)
            .map(RustEmitter::facetName)
            .collect(Collectors.toSet());
    currentErrable = symbolTable.isErrable(file);
    currentTypes = new ExprTypes(symbolTable, file);
    propagating = computePropagating(vajram, facetNames);
    ExprEmitter exprs =
        new ExprEmitter(
                inputNames,
                injectionNames,
                boundaryTypeNames,
                localFacetNames,
                stringFacetNames,
                symbolTable,
                arenaFacetNames)
            .withObjectNames(objectNames(vajram))
            .withTypes(currentTypes)
            .withOutputType(vajram.outputType());

    boolean inputsHaveLifetime = !vajram.inputs().isEmpty();
    emitInputsStruct(w, vajram, typeName, inputsHaveLifetime);
    boolean hasInjections = !vajram.injections().isEmpty();
    if (hasInjections) {
      emitDepsStruct(w, vajram, typeName);
    }

    Completion completion = symbolTable.completionOf(file);
    String inputsTypeRef = typeName + "Inputs" + (inputsHaveLifetime ? "<'i>" : "");
    // `'i` (Inputs struct fields) is kept independent of `'a` (this call's own arena/output
    // lifetime): a `local` facet's intermediate dependency calls borrow from short-lived scratch
    // arenas for their inputs, which must not force this call's own (possibly caller-chosen,
    // longer-lived) `'a` to shrink to match.
    String lifetimeParams = "'a" + (inputsHaveLifetime ? ", 'i" : "");
    // An errable Vajram yields one `Result` per input, so a failing input doesn't fail the batch.
    String elemType = TypeMapper.toRustReturnType(vajram.outputType(), currentErrable);
    String batchReturnType = "Vec<" + elemType + ">";
    String signature =
        "pub "
            + (completion.isAsync() ? "async " : "")
            + "fn call<"
            + lifetimeParams
            + ", I: crate::keka_rt::Injector + 'static>(_inputs: Vec<"
            + inputsTypeRef
            + ">"
            + ", _arena: &'a Arena"
            + ", _context: &crate::keka_rt::AppContext<I>"
            + ") -> "
            + batchReturnType;
    w.openBlock(signature);
    if (hasInjections) {
      w.line("let _deps = " + typeName + "_Injections::instance(_context);");
    }
    w.line("let __n = _inputs.len();");
    if (completion.isAsync()) {
      // Facet futures are `async move` blocks: re-borrow so each captures a `Copy` reference rather
      // than moving the owned batch (or injections) into the first block that mentions it.
      w.line("let _inputs = &_inputs;");
      if (hasInjections) {
        w.line("let _deps = &*_deps;");
      }
    }
    emitBody(w, vajram, exprs, completion, facetNames, localFacetNames, elemType);
    w.closeBlock();
  }

  /** Inputs and facets whose declared type is an object model ({@code `obj}). */
  private Set<String> objectNames(VajramDef vajram) {
    Set<String> result = new LinkedHashSet<>();
    vajram.inputs().stream()
        .filter(input -> isObjectType(input.type()))
        .forEach(input -> result.add(input.name()));
    for (ComputedFacet facet : vajram.computedFacets()) {
      if (isObjectType(declaredType(facet)) && !isFanoutDependency(facet)) {
        result.add(facetName(facet));
      }
    }
    return result;
  }

  private boolean isObjectType(TypeRef type) {
    var model = symbolTable.model(type.name());
    return model != null && model.isObject() && !type.errable();
  }

  /**
   * Walks facets in declaration order (a facet only references earlier ones) to find those that
   * propagate failure per input - see {@link #propagating}.
   */
  private Set<String> computePropagating(VajramDef vajram, Set<String> facetNames) {
    Set<String> result = new LinkedHashSet<>();
    for (ComputedFacet facet : vajram.computedFacets()) {
      String name = facetName(facet);
      Set<String> refs = new LinkedHashSet<>();
      collectFacetRefs(facet, facetNames, refs);
      refs.remove(name);
      boolean tainted = refs.stream().anyMatch(result::contains);
      if (!isResultVector(facet, tainted)) {
        continue;
      }
      // A non-fanout facet declared `T?` hands its consumers the Result itself.
      boolean handled =
          !isFanoutDependency(facet)
              && !isCallType(declaredType(facet))
              && elementType(facet).errable();
      if (!handled) {
        result.add(name);
      }
    }
    return result;
  }

  /** Whether the facet's batch vector holds a {@code Result} per input. */
  private boolean isResultVector(ComputedFacet facet, boolean tainted) {
    if (tainted || canFailPerElement(facet)) {
      return true;
    }
    if (facet instanceof Dependency dependency) {
      boolean calleeErrable =
          symbolTable.isErrableCallee(currentFile, dependency.invocation().vajramName());
      // A fanned-out facet of plain `T` collapses its elements' failures into one per input.
      // The same holds for a `Call` facet, whose response (when `T?`) stays inside the pair.
      // A plain facet declared `T?` holds a Result per input even if the callee cannot fail.
      return isFanoutDependency(facet) || isCallType(dependency.type())
          ? calleeErrable && !elementType(dependency).errable()
          : calleeErrable || elementType(dependency).errable();
    }
    return false;
  }

  private static boolean isFanoutDependency(ComputedFacet facet) {
    return facet instanceof Dependency dependency
        && (dependency.fanout() || dependency.invocation().fanout());
  }

  /** {@code Call<Req, Resp>...}: each fanned element is paired with the request that made it. */
  private static boolean isCallType(TypeRef type) {
    return "Call".equals(type.name()) && type.typeArgs().size() == 2;
  }

  /** The type of one fanned element's response: {@code Resp} of a {@code Call}, else the type. */
  private static TypeRef elementType(ComputedFacet facet) {
    TypeRef type = declaredType(facet);
    return isCallType(type) ? type.typeArgs().get(1) : type;
  }

  private static TypeRef declaredType(ComputedFacet facet) {
    return facet instanceof Field field ? field.type() : ((Dependency) facet).type();
  }

  private static boolean isLocal(ComputedFacet facet) {
    if (facet instanceof Field field) {
      return VajramAnnotation.has(field.annotations(), "local");
    } else if (facet instanceof Dependency dependency) {
      return VajramAnnotation.has(dependency.annotations(), "local");
    }
    throw new IllegalStateException("Unhandled computed facet kind: " + facet.getClass());
  }

  /** A facet whose Rust binding is a single string: not fanned out and not errable. */
  private static boolean isPlainStringFacet(ComputedFacet facet) {
    TypeRef type;
    boolean fanout;
    if (facet instanceof Field field) {
      type = field.type();
      fanout = field.fanout();
    } else if (facet instanceof Dependency dependency) {
      type = dependency.type();
      fanout = dependency.fanout();
    } else {
      throw new IllegalStateException("Unhandled computed facet kind: " + facet.getClass());
    }
    return "string".equals(type.name()) && !fanout && !type.errable();
  }

  private static String facetName(ComputedFacet facet) {
    if (facet instanceof Field field) {
      return field.name();
    } else if (facet instanceof Dependency dependency) {
      return dependency.name();
    }
    throw new IllegalStateException("Unhandled computed facet kind: " + facet.getClass());
  }

  /**
   * Every facet is a <i>vector</i> with one entry per input in the batch ({@code __n} entries), and
   * every dependency is invoked once for the whole batch - never once per input. Per-input logic
   * (field values, resolver expressions, the output block) runs in a loop over the batch, binding
   * each referenced facet to its entry at that index.
   */
  private void emitBody(
      RustWriter w,
      VajramDef vajram,
      ExprEmitter exprs,
      Completion completion,
      Set<String> facetNames,
      Set<String> localFacetNames,
      String elemType) {
    List<ComputedFacet> facets = vajram.computedFacets();
    // Every `local` dependency invocation needs some arena to hand the callee as its own output
    // arena (the callee always requires one), even though the result is discarded/owned rather
    // than escaping this call. One arena, declared once here and shared by every `local`
    // dependency in this Vajram, is enough - it (and everything bump-allocated into it) is freed
    // by ordinary drop when `call` returns.
    boolean hasLocalDependencies =
        facets.stream()
            .anyMatch(
                facet -> facet instanceof Dependency && localFacetNames.contains(facetName(facet)));
    if (hasLocalDependencies) {
      w.line("let __locals = Arena::new();");
    }
    if (completion.isAsync()) {
      emitAsyncFacetsGraph(
          w, facets, exprs, completion, facetNames, localFacetNames, hasLocalDependencies);
    } else {
      for (ComputedFacet facet : facets) {
        boolean local = localFacetNames.contains(facetName(facet));
        w.line(
            "let "
                + facetName(facet)
                + " = "
                + emitFacetVector(
                    facet, exprs, completion, facetNames, local, local ? "(&__locals)" : "_arena")
                + ";");
      }
    }
    emitOutputBlock(w, vajram, completion, exprs, facetNames, elemType);
  }

  /** The batch-wide value of a facet: a {@code Vec} with one entry per input. */
  private String emitFacetVector(
      ComputedFacet facet,
      ExprEmitter exprs,
      Completion completion,
      Set<String> facetNames,
      boolean local,
      String targetArena) {
    Set<String> refs = new LinkedHashSet<>();
    collectFacetRefs(facet, facetNames, refs);
    refs.remove(facetName(facet));
    if (facet instanceof Field field) {
      // `Arena::alloc` (bumpalo) returns `&mut T`, which is never `Clone`; reborrow immutably so
      // the per-input entries can be cloned out (and `Shared`, in the async path) like any other
      // facet.
      String value = exprs.emitAs(field.value(), field.type());
      return collectPerInput(
          refs, local ? value : "&*_arena.alloc(" + value + ")", false, canFailPerElement(field));
    }
    Dependency dependency = (Dependency) facet;
    return emitBatchedInvocation(
        dependency.invocation(),
        dependency.fanout(),
        elementType(dependency).errable(),
        isCallType(dependency.type()),
        completion,
        exprs,
        facetNames,
        targetArena,
        refs);
  }

  /**
   * Loops over the batch, running {@code itemExpr} once per input with {@code refs} bound to that
   * input's entry, and collects the results into a {@code Vec}. A loop (not a closure) so the
   * expression can contain {@code .await}. {@code itemIsResult}: {@code itemExpr} already is a
   * {@code Result}. If any referenced facet fails for an input, that input's entry is the {@code
   * Err} and {@code itemExpr} isn't evaluated for it.
   */
  private String collectPerInput(Set<String> refs, String itemExpr, boolean itemIsResult) {
    return collectPerInput(refs, itemExpr, itemIsResult, false);
  }

  /** {@code canFail}: the item expression itself may fail its element ({@code break '__item}). */
  private String collectPerInput(
      Set<String> refs, String itemExpr, boolean itemIsResult, boolean canFail) {
    if (!isTainted(refs) && !canFail) {
      return "{ let mut __v = Vec::with_capacity(__n); for __i in 0..__n { "
          + perInputBindings(refs)
          + "__v.push("
          + itemExpr
          + "); } __v }";
    }
    return "{ let mut __v = Vec::with_capacity(__n); for __i in 0..__n { __v.push('__item: { "
        + perInputBindings(refs)
        + (itemIsResult ? itemExpr : "Ok(" + itemExpr + ")")
        + " }); } __v }";
  }

  private boolean isTainted(Set<String> refs) {
    return refs.stream().anyMatch(propagating::contains);
  }

  /**
   * Binds {@code inputs} to the current input and each referenced facet to its entry at the current
   * index, so per-input expressions read exactly like they would for a single input. A referenced
   * propagating facet is unwrapped: if it failed for this input, control {@code break}s out of the
   * enclosing {@code '__item} block with that error (the caller must provide that block - see
   * {@link #isTainted}).
   */
  private String perInputBindings(Set<String> refs) {
    StringBuilder sb = new StringBuilder("let _inputs = &_inputs[__i]; ");
    for (String ref : refs) {
      if (propagating.contains(ref)) {
        sb.append("let ")
            .append(ref)
            .append(" = match Clone::clone(&")
            .append(ref)
            .append("[__i]) { Ok(__v) => __v, Err(__e) => break '__item Err(__e) }; ");
      } else {
        sb.append("let ").append(ref).append(" = Clone::clone(&").append(ref).append("[__i]); ");
      }
    }
    return sb.toString();
  }

  /**
   * Async Vajrams run every facet as a not-detached future (no spawning - detached tasks would need
   * {@code 'static} data, which is incompatible with borrowing this call's arena). Each facet is
   * wrapped as a {@code futures::future::Shared} future (memoizing, poll-anywhere, requires {@code
   * Output: Clone}), resolving to an {@code Rc<Vec<_>>} so sharing it doesn't copy the batch. A
   * facet's own async block clones+awaits only the {@code Shared} futures of the facets it actually
   * references (per {@link #collectFacetRefs}) - never every other facet that merely happens to be
   * declared nearby. All facets are then driven concurrently with a single flat {@code
   * futures::join!} over every facet in this call, so independent facets still start immediately,
   * and each facet blocks on exactly - and only - the futures it needs.
   *
   * <p>The source list is already declared in a valid dependency order (a facet can only reference
   * facets declared earlier - the same assumption the sync path relies on), so facets are emitted
   * in that same original order; no separate topological sort is required.
   */
  private void emitAsyncFacetsGraph(
      RustWriter w,
      List<ComputedFacet> facets,
      ExprEmitter exprs,
      Completion completion,
      Set<String> facetNames,
      Set<String> localFacetNames,
      boolean hasLocalDependencies) {
    if (hasLocalDependencies) {
      // `async move` blocks capture every free variable they reference *by move*. Referencing
      // `__locals` (the Arena itself) by name inside a block would move the whole arena in,
      // leaving the returned `&T` dangling once that (now block-owned) arena drops with the
      // future. Take the reference once, outside every block, instead - a `&Arena` is `Copy`, so
      // each `async move` block below only captures a pointer.
      w.line("let __locals_ref = &__locals;");
    }
    List<String> allNames = new ArrayList<>();
    for (ComputedFacet facet : facets) {
      String name = facetName(facet);
      boolean local = localFacetNames.contains(name);
      Set<String> referenced = new LinkedHashSet<>();
      collectFacetRefs(facet, facetNames, referenced);
      referenced.remove(name);
      // Cloning a dependency's `Shared` future *inside* its `async move` block would move the
      // original into that block, leaving it inaccessible to the final `join!` and to siblings
      // that also depend on it. So clone outside, as its own statement, and move only the clone.
      StringBuilder depAwaits = new StringBuilder();
      for (String dep : referenced) {
        String cloneVar = "_" + name + "_needs_" + dep;
        w.line("let " + cloneVar + " = _" + dep + "_fut.clone();");
        depAwaits.append("let ").append(dep).append(" = ").append(cloneVar).append(".await; ");
      }
      String targetArena = local && facet instanceof Dependency ? "__locals_ref" : "_arena";
      String vector = emitFacetVector(facet, exprs, completion, facetNames, local, targetArena);
      w.line(
          "let "
              + "_"
              + name
              + "_fut = async move { "
              + depAwaits
              + "Rc::new("
              + vector
              + ") }.boxed_local().shared();");
      allNames.add(name);
    }
    if (allNames.size() == 1) {
      String name = allNames.get(0);
      w.line("let " + name + " = _" + name + "_fut.clone().await;");
    } else if (allNames.size() > 1) {
      String lhs = String.join(", ", allNames);
      String rhs =
          allNames.stream().map(n -> "_" + n + "_fut.clone()").collect(Collectors.joining(", "));
      w.line("let (" + lhs + ") = futures::join!(" + rhs + ");");
    }
  }

  /**
   * Collects every referenced facet name (field or dependency) reachable from a facet's own body.
   */
  private void collectFacetRefs(ComputedFacet facet, Set<String> facetNames, Set<String> out) {
    if (facet instanceof Field field) {
      collectVarNames(field.value(), facetNames, out);
    } else if (facet instanceof Dependency dependency) {
      collectInvocationRefs(dependency.invocation(), facetNames, out);
    }
  }

  private void collectInvocationRefs(
      DependencyInvocation invocation, Set<String> facetNames, Set<String> out) {
    for (DepInputResolver resolver : invocation.resolvers()) {
      if (resolver instanceof DepInputResolver.Stat stat) {
        stat.values().forEach(value -> collectVarNames(value, facetNames, out));
      } else if (resolver instanceof DepInputResolver.Func func) {
        collectVarNames(func.body(), facetNames, out);
      }
    }
  }

  private void collectVarNames(LogicBlock block, Set<String> facetNames, Set<String> out) {
    block.statements().forEach(statement -> collectVarNames(statement, facetNames, out));
    if (block.yield() != null) {
      block.yield().values().forEach(value -> collectVarNames(value, facetNames, out));
    }
  }

  private void collectVarNames(Statement statement, Set<String> facetNames, Set<String> out) {
    if (statement instanceof Statement.Assign a) {
      collectVarNames(a.value(), facetNames, out);
    } else if (statement instanceof Statement.Expression e) {
      collectVarNames(e.value(), facetNames, out);
    } else if (statement instanceof Statement.Fail t) {
      collectVarNames(t.value(), facetNames, out);
    }
  }

  private void collectVarNames(Expr expr, Set<String> facetNames, Set<String> out) {
    if (expr instanceof Expr.VarUse v) {
      if (facetNames.contains(v.name())) {
        out.add(v.name());
      }
    } else if (expr instanceof Expr.Array a) {
      a.elements().forEach(e -> collectVarNames(e, facetNames, out));
    } else if (expr instanceof Expr.Not n) {
      collectVarNames(n.operand(), facetNames, out);
    } else if (expr instanceof Expr.Neg n) {
      collectVarNames(n.operand(), facetNames, out);
    } else if (expr instanceof Expr.Lambda lambda) {
      List<Expr> parts = new ArrayList<>();
      addBlockParts(lambda.body(), parts);
      parts.forEach(part -> collectVarNames(part, facetNames, out));
    } else if (expr instanceof Expr.BinaryOp b) {
      collectVarNames(b.left(), facetNames, out);
      collectVarNames(b.right(), facetNames, out);
    } else if (expr instanceof Expr.MethodRef m) {
      collectVarNames(m.target(), facetNames, out);
    } else if (expr instanceof Expr.MemberAccess m) {
      collectVarNames(m.target(), facetNames, out);
    } else if (expr instanceof Expr.ChainedCall c) {
      collectVarNames(c.target(), facetNames, out);
      collectVarNames(c.call(), facetNames, out);
    } else if (expr instanceof Expr.Call c) {
      c.args().forEach(arg -> collectVarNames(arg, facetNames, out));
    } else if (expr instanceof Expr.NewModel newModel) {
      newModel.arguments().forEach(argument -> collectVarNames(argument.value(), facetNames, out));
    } else if (expr instanceof Expr.If conditional) {
      conditionalParts(conditional).forEach(part -> collectVarNames(part, facetNames, out));
    } else if (expr instanceof Expr.IsTest test) {
      collectVarNames(test.subject(), facetNames, out);
    } else if (expr instanceof Expr.FuncChain fc) {
      fc.calls().forEach(call -> collectVarNames(call, facetNames, out));
    }
    // VarUse (handled above), StringLiteral, IntLiteral, BoolLiteral, GrouperRef: no children.
  }

  /** The subject, every arm's test and value, and the else value of a conditional. */
  private static boolean conditionalThrows(Expr.If conditional) {
    List<LogicBlock> blocks = new ArrayList<>();
    conditional.arms().forEach(arm -> blocks.add(arm.block()));
    if (conditional.elseBlock() != null) {
      blocks.add(conditional.elseBlock());
    }
    return blocks.stream()
        .anyMatch(block -> block.statements().stream().anyMatch(Statement.Fail.class::isInstance));
  }

  private static List<Expr> conditionalParts(Expr.If conditional) {
    List<Expr> parts = new ArrayList<>();
    if (conditional.subject() != null) {
      parts.add(conditional.subject());
    }
    for (Expr.IfArm arm : conditional.arms()) {
      if (arm.test() != null) {
        parts.add(arm.test());
      }
      addBlockParts(arm.block(), parts);
    }
    if (conditional.elseBlock() != null) {
      addBlockParts(conditional.elseBlock(), parts);
    }
    return parts;
  }

  private static void addBlockParts(LogicBlock block, List<Expr> parts) {
    for (Statement statement : block.statements()) {
      if (statement instanceof Statement.Assign assign) {
        parts.add(assign.value());
      } else if (statement instanceof Statement.Expression expression) {
        parts.add(expression.value());
      } else if (statement instanceof Statement.Fail thrown) {
        parts.add(thrown.value());
      }
    }
    if (block.yield() != null) {
      parts.addAll(block.yield().values());
    }
  }

  private void emitInputsStruct(
      RustWriter w, VajramDef vajram, String typeName, boolean hasLifetime) {
    w.openBlock(
        "#[derive(Debug, Clone)]\npub struct " + typeName + "Inputs" + (hasLifetime ? "<'i>" : ""));
    for (InputDecl input : vajram.inputs()) {
      w.line("pub " + input.name() + ": " + TypeMapper.toRustOwnedType(input.type(), "i") + ",");
    }
    w.closeBlock();
    w.blank();
  }

  private void emitDepsStruct(RustWriter w, VajramDef vajram, String typeName) {
    String injectionsType = typeName + "_Injections";
    w.openBlock("pub struct " + injectionsType);
    for (InjectionDecl injection : vajram.injections()) {
      w.line(
          "pub "
              + injection.name()
              + ": Rc<dyn crate::keka_rt::Provider<"
              + TypeMapper.toRustValueType(injection.type())
              + ">>,");
    }
    w.closeBlock();
    w.openBlock("impl " + injectionsType);
    w.openBlock(
        "fn new<I: crate::keka_rt::Injector + 'static>(_context: &crate::keka_rt::AppContext<I>) -> Rc<Self>");
    w.line("Rc::new(Self {");
    for (InjectionDecl injection : vajram.injections()) {
      w.line(
          injection.name()
              + ": _context.injector()."
              + "get_provider"
              + "(crate::keka_rt::InjectionKey::new(\""
              + fullyQualifiedInjectionTypeName(injection)
              + "\", &["
              + VajramAnnotation.names(injection.annotations()).stream()
                  .map(annotation -> "\"" + annotation + "\"")
                  .collect(Collectors.joining(", "))
              + "]), _context),");
    }
    w.line("})");
    w.closeBlock();
    w.openBlock(
        "fn instance<I: crate::keka_rt::Injector + 'static>(_context: &crate::keka_rt::AppContext<I>) -> Rc<Self>");
    w.line("_context.injection_instance(\"" + injectionsType + "\", || Self::new(_context))");
    w.closeBlock();
    w.closeBlock();
    w.blank();
  }

  private String fullyQualifiedInjectionTypeName(InjectionDecl injection) {
    String typeName = injection.type().name();
    if (TypeMapper.isPrimitive(typeName)) {
      return typeName;
    }
    return currentFile.imports().stream()
        .filter(imported -> imported.vajramName().equals(typeName))
        .map(imported -> String.join(".", imported.sourceSegments()) + "." + typeName)
        .findFirst()
        .orElseGet(
            () ->
                "ConsoleWriter".equals(typeName)
                    ? "lang.process.ConsoleWriter"
                    : String.join(".", currentFile.packageSegments()) + "." + typeName);
  }

  private void emitOutputBlock(
      RustWriter w,
      VajramDef vajram,
      Completion completion,
      ExprEmitter exprs,
      Set<String> facetNames,
      String elemType) {
    OutputBlock block = vajram.outputBlock();
    boolean errable = currentErrable;
    if (block instanceof OutputBlock.Logic logic) {
      Set<String> refs = new LinkedHashSet<>();
      collectVarNames(logic.body(), facetNames, refs);
      addUnnamedFacets(vajram, refs);
      // Explicit element type: `arena.alloc` yields `&mut T`, which must coerce to the `&T` return.
      w.line("let mut __out: Vec<" + elemType + "> = Vec::with_capacity(__n);");
      String body =
          exprs.emitOwnedBlockBody(logic.body().statements(), logic.body().yield(), errable);
      // A labeled block lets an `err` statement (or a failed facet) fail just this input, not the
      // whole batch.
      w.line(
          "for __i in 0..__n { "
              + (errable
                  ? "__out.push('__item: { " + perInputBindings(refs) + body + " }); }"
                  : perInputBindings(refs) + "__out.push({ " + body + " }); }"));
      w.line("__out");
    } else if (block instanceof OutputBlock.Delegate delegate) {
      w.append(emitDelegate(vajram, delegate, errable, completion, exprs, facetNames));
    } else {
      throw new IllegalStateException("Unhandled output block kind: " + block.getClass());
    }
  }

  /**
   * The output reads every unnamed facet, so that an input whose unnamed facet failed (an {@code
   * err} written directly in the body) fails too.
   */
  private static void addUnnamedFacets(VajramDef vajram, Set<String> refs) {
    for (ComputedFacet facet : vajram.computedFacets()) {
      if (facet.unnamed()) {
        refs.add(facet.name());
      }
    }
  }

  private String emitDelegate(
      VajramDef vajram,
      OutputBlock.Delegate delegate,
      boolean errable,
      Completion completion,
      ExprEmitter exprs,
      Set<String> facetNames) {
    DependencyInvocation invocation = delegate.invocation();
    StringBuilder sb = new StringBuilder();
    for (var block : invocation.extraAnnotatedBlocks()) {
      sb.append("// NOTE: ignoring `")
          .append(String.join(" ", VajramAnnotation.names(block.annotations())))
          .append("` clause - not modeled by this compiler yet\n");
    }
    Set<String> refs = new LinkedHashSet<>();
    collectInvocationRefs(invocation, facetNames, refs);
    addUnnamedFacets(vajram, refs);
    // The output block's own result always feeds this Vajram's return value, so it always
    // allocates directly into the received output arena, never a throwaway scratch.
    String call =
        emitBatchedInvocation(
            invocation, false, false, false, completion, exprs, facetNames, "_arena", refs);
    // The callee yields one `Result` per input iff it is errable; adapt to this Vajram's own
    // errability per input.
    // (A delegate reading a failed facet already yields a `Result` per input.)
    boolean calleeErrable = isCalleeErrable(invocation.vajramName()) || isTainted(refs);
    if (invocation.errableFallback() != null) {
      String fallback = exprs.emit(invocation.errableFallback());
      call =
          call
              + ".into_iter().map(|__r| "
              + (errable ? "Ok(__r." + fallback + ")" : "__r." + fallback)
              + ").collect::<Vec<_>>()";
    } else if (errable && !calleeErrable) {
      call = call + ".into_iter().map(Ok).collect::<Vec<_>>()";
    }
    sb.append("return ").append(call).append(";");
    return sb.toString();
  }

  /**
   * Invokes a dependency once for the whole batch. The callee receives one inputs struct per input
   * (or, for a fanned-out resolver, one per element of every input's fanned collection, flattened
   * into a single batch), so the callee's own logic also runs vectorized. Returns an expression
   * evaluating to a {@code Vec} with one entry per input: the callee's single output for a plain
   * dependency, or a {@code Vec} of its outputs for a fanout.
   */
  private String emitBatchedInvocation(
      DependencyInvocation invocation,
      boolean declaredFanout,
      boolean elementsHandled,
      boolean pairing,
      Completion callerCompletion,
      ExprEmitter exprs,
      Set<String> facetNames,
      String targetArena,
      Set<String> refs) {
    VajramFile callee = symbolTable.lookup(invocation.vajramName());
    String calleeModule = calleeModule(callee, invocation.vajramName());
    String calleeType = Naming.capitalize(invocation.vajramName());
    String contextArg = ", _context";
    String arenaArg = ", " + targetArena;

    var systemVajram = SystemVajram.lookup(invocation.vajramName(), currentFile.imports());
    if (systemVajram.isPresent()) {
      // System vajrams are inlined per input (they're runtime primitives, not generated modules).
      String perInput =
          switch (systemVajram.get()) {
            case READ_FILE_AS_STRING -> emitReadFileAsString(invocation, exprs, targetArena);
            case CONCAT_STRINGS -> emitConcatStrings(invocation, exprs, targetArena);
            case CALL_HTTP -> emitCallHttp(invocation, exprs, targetArena);
          };
      return collectPerInput(refs, perInput, systemVajram.get().completion().isAsync());
    }

    String inputsType = calleeModule + "::" + calleeType + "Inputs";
    String bindings = perInputBindings(refs);
    boolean tainted = isTainted(refs);
    // A facet declared `T?` on a non-errable callee: its results are lifted into `Ok`s, so the rest
    // of the lowering sees exactly what an errable callee would have returned.
    boolean lift = elementsHandled && !isCalleeErrable(invocation.vajramName());
    boolean calleeErrable = lift || isCalleeErrable(invocation.vajramName());
    DepInputResolver fannedResolver = findFanned(invocation, declaredFanout);
    if (fannedResolver == null) {
      List<String> fieldList = new ArrayList<>();
      for (DepInputResolver resolver : invocation.resolvers()) {
        fieldList.addAll(fieldAssignments(resolver, invocation.vajramName(), exprs, targetArena));
      }
      String inputs = inputsType + " { " + String.join(", ", fieldList) + " }";
      if (!tainted && !pairing) {
        String batch = collectPerInput(refs, inputs, false);
        return liftIf(
            lift,
            asyncInvocation(
                calleeModule + "::call(" + batch + arenaArg + contextArg + ")",
                invocation.vajramName()));
      }
      // Some of this call's inputs may have failed upstream: only the surviving ones go to the
      // callee, and its outputs are scattered back to their original positions.
      String call =
          liftIf(
              lift,
              asyncInvocation(
                  calleeModule
                      + "::call(__ins.iter().filter_map(|_r| _r.as_ref().ok().cloned()).collect()"
                      + arenaArg
                      + contextArg
                      + ")",
                  invocation.vajramName()));
      return "{ let __ins: Vec<Result<"
          + inputsType
          + ", VajramError>> = { let mut __v = Vec::with_capacity(__n); for __i in 0..__n { "
          + "__v.push('__item: { "
          + bindings
          + "Ok("
          + inputs
          + ") }); } __v }; let mut __results = "
          + call
          + ".into_iter(); __ins.into_iter().map(|_r| match _r { Ok("
          + (pairing ? "_q" : "_")
          + ") => "
          + (pairing
              ? pairedCall(calleeErrable, elementsHandled, tainted)
              : calleeErrable ? "__results.next().unwrap()" : "Ok(__results.next().unwrap())")
          // An untainted pairing has no failed inputs, and its entries are bare `Call`s.
          + (!pairing || isPairedResult(calleeErrable, elementsHandled, tainted)
              ? ", Err(_e) => Err(_e)"
              : ", Err(_) => unreachable!()")
          + " }).collect::<Vec<_>>() }";
    }

    String fannedField =
        fannedResolver.targetInputs().isEmpty() ? "value" : fannedResolver.targetInputs().get(0);
    String fannedExpr = resolverValueTexts(fannedResolver, exprs).stream().findFirst().orElse("[]");
    if (fannedResolver instanceof DepInputResolver.Stat stat
        && stat.values().size() == 1
        && stat.values().get(0) instanceof com.flipkart.krystal.keka.rust.ast.Expr.VarUse varUse
        && facetNames.contains(varUse.name())) {
      fannedExpr += ".clone()";
    }
    List<String> otherFields = new ArrayList<>();
    for (DepInputResolver resolver : invocation.resolvers()) {
      if (resolver != fannedResolver) {
        otherFields.addAll(fieldAssignments(resolver, invocation.vajramName(), exprs, targetArena));
      }
    }
    String restFields = otherFields.isEmpty() ? "" : ", " + String.join(", ", otherFields);
    String groupOf =
        fannedExpr
            + ".into_iter().map(|_it| "
            + inputsType
            + " { "
            + fannedField
            + ": "
            + targetArena
            + ".alloc(_it)"
            + restFields
            + " }).collect::<Vec<_>>()";
    // A plain-`T` fanout of an errable callee fails an input only if all of its elements failed.
    boolean collapse = calleeErrable && !elementsHandled;
    if (pairing) {
      return emitPairedFanout(
          invocation,
          lift,
          calleeModule,
          inputsType,
          groupOf,
          bindings,
          arenaArg + contextArg,
          calleeErrable,
          elementsHandled,
          tainted || collapse);
    }
    if (!tainted && !collapse) {
      String call =
          liftIf(
              lift,
              asyncInvocation(
                  calleeModule
                      + "::call(__groups.into_iter().flatten().collect()"
                      + arenaArg
                      + contextArg
                      + ")",
                  invocation.vajramName()));
      // Flatten every input's fanned inputs into one callee batch, then split the callee's outputs
      // back into one group per input using the recorded group sizes.
      return "{ let mut __groups = Vec::with_capacity(__n); for __i in 0..__n { "
          + bindings
          + "__groups.push("
          + groupOf
          + "); } "
          + "let __sizes: Vec<usize> = __groups.iter().map(|_g| _g.len()).collect(); "
          + "let mut __results = "
          + call
          + ".into_iter(); "
          + "__sizes.into_iter().map(|_size| __results.by_ref().take(_size).collect::<Vec<_>>()).collect::<Vec<_>>() }";
    }
    // Same, but an input can fail as a whole (a failed upstream facet, or a failed element): its
    // group is left out of the callee batch and its entry is the `Err`.
    String call =
        liftIf(
            lift,
            asyncInvocation(
                calleeModule
                    + "::call(__groups.into_iter().filter_map(|_g| _g.ok()).flatten().collect()"
                    + arenaArg
                    + contextArg
                    + ")",
                invocation.vajramName()));
    String group = collapse ? collapseGroup() : "Ok(_group)";
    return "{ let mut __groups: Vec<Result<Vec<"
        + inputsType
        + ">, VajramError>> = Vec::with_capacity(__n); for __i in 0..__n { "
        + "__groups.push('__item: { "
        + bindings
        + "Ok("
        + groupOf
        + ") }); } "
        + "let __sizes: Vec<Result<usize, VajramError>> = __groups.iter().map(|_g| _g.as_ref().map(|_g| _g.len()).map_err(|_e| _e.clone())).collect(); "
        + "let mut __results = "
        + call
        + ".into_iter(); "
        + "__sizes.into_iter().map(|_size| match _size { Ok(_size) => { let _group = __results.by_ref().take(_size).collect::<Vec<_>>(); "
        + group
        + " } Err(_e) => Err(_e) }).collect::<Vec<_>>() }";
  }

  /**
   * One {@code Call<_, T> x = dep(...)}: the response of a single call paired with its request
   * {@code _q}. A plain-{@code T} response that failed fails the input.
   */
  private static String pairedCall(boolean calleeErrable, boolean handled, boolean tainted) {
    boolean outerResult = isPairedResult(calleeErrable, handled, tainted);
    String response = "__results.next().unwrap()";
    if (calleeErrable && !handled) {
      return "match "
          + response
          + " { Ok(_v) => Ok(Call { req: _q, resp: _v }), Err(_e) => Err(_e) }";
    }
    String pair = "Call { req: _q, resp: " + response + " }";
    return outerResult ? "Ok(" + pair + ")" : pair;
  }

  /** Whether a {@code Call<_, T>} facet's entry is a {@code Result} rather than a bare pair. */
  private static boolean isPairedResult(boolean calleeErrable, boolean handled, boolean tainted) {
    return tainted || (calleeErrable && !handled);
  }

  /**
   * Turns a non-errable callee's {@code Vec<T>} of outputs into the {@code Vec<Result<T, _>>} an
   * errable callee returns, for a facet declared {@code T?}.
   */
  private static String liftIf(boolean lift, String call) {
    return lift ? "(" + call + ").into_iter().map(Ok::<_, VajramError>).collect::<Vec<_>>()" : call;
  }

  /**
   * A {@code Call<_, T>...} fanout: every input gets a {@code Vec} of {@code Call { req, resp }}
   * pairs, so a consumer always knows which request each response answers. Failed elements are
   * dropped for a plain {@code T} (the input fails with the first error only if all failed) and
   * kept, as a {@code Result} response, for {@code T?}. A group that failed upstream is an {@code
   * Err} entry iff {@code outerResult}.
   */
  private String emitPairedFanout(
      DependencyInvocation invocation,
      boolean lift,
      String calleeModule,
      String inputsType,
      String groupOf,
      String bindings,
      String callArgs,
      boolean calleeErrable,
      boolean handled,
      boolean outerResult) {
    String call =
        liftIf(
            lift,
            asyncInvocation(
                calleeModule
                    + "::call(__groups.iter().filter_map(|_g| _g.as_ref().ok()).flatten().cloned().collect()"
                    + callArgs
                    + ")",
                invocation.vajramName()));
    String pairs =
        calleeErrable && !handled
            ? "{ let mut _pairs = Vec::new(); let mut _first_err = None; for (_q, _r) in _reqs.into_iter().zip(_resps) { match _r { Ok(_v) => _pairs.push(Call { req: _q, resp: _v }), Err(_e) => { _first_err.get_or_insert(_e); } } } match (_pairs.is_empty(), _first_err) { (true, Some(_e)) => Err(_e), _ => Ok(_pairs) } }"
            : "Ok(_reqs.into_iter().zip(_resps).map(|(_q, _r)| Call { req: _q, resp: _r }).collect::<Vec<_>>())";
    String perGroup =
        "match _g { Ok(_reqs) => { let _resps = __results.by_ref().take(_reqs.len()).collect::<Vec<_>>(); "
            + pairs
            + " } Err(_e) => Err(_e) }";
    return "{ let mut __groups: Vec<Result<Vec<"
        + inputsType
        + ">, VajramError>> = Vec::with_capacity(__n); for __i in 0..__n { "
        + "__groups.push('__item: { "
        + bindings
        + "Ok("
        + groupOf
        + ") }); } let mut __results = "
        + call
        + ".into_iter(); __groups.into_iter().map(|_g| "
        + (outerResult
            ? perGroup
            : "match (" + perGroup + ") { Ok(_x) => _x, Err(_) => unreachable!() }")
        + ").collect::<Vec<_>>() }";
  }

  /**
   * Collapses a fanned-out group of per-element {@code Result}s into one {@code Result} for the
   * input: the failed elements are dropped, and the input fails (with the first error) only if
   * every element failed. This "all must fail" policy is the default; a future annotation will
   * select "any element fails" instead - this is the single place to branch on it.
   */
  private static String collapseGroup() {
    return "{ let mut _oks = Vec::new(); let mut _first_err = None; for _r in _group { match _r { Ok(_v) => _oks.push(_v), Err(_e) => { _first_err.get_or_insert(_e); } } } match (_oks.is_empty(), _first_err) { (true, Some(_e)) => Err(_e), _ => Ok(_oks) } }";
  }

  static String calleeModule(@Nullable VajramFile callee, String vajramName) {
    if (callee == null) {
      return Naming.toSnakeCase(vajramName);
    }
    String packagePath =
        callee.packageSegments().stream()
            .map(Naming::toSnakeCase)
            .collect(Collectors.joining("::"));
    return "crate::"
        + (packagePath.isEmpty() ? "" : packagePath + "::")
        + Naming.sourceModuleName(callee.sourcePath())
        + "::"
        + Naming.toSnakeCase(callee.vajram().name());
  }

  /** An errable callee's per-input {@code Result}s are left for the consumer to inspect. */
  private String asyncInvocation(String call, String vajramName) {
    VajramFile callee = symbolTable.lookup(vajramName);
    boolean async = callee != null && symbolTable.completionOf(callee).isAsync();
    return async ? call + ".await" : call;
  }

  private String emitReadFileAsString(
      DependencyInvocation invocation, ExprEmitter exprs, String targetArena) {
    for (DepInputResolver resolver : invocation.resolvers()) {
      if (resolver instanceof DepInputResolver.Stat stat
          && stat.targetInputs().size() == 1
          && "path".equals(stat.targetInputs().get(0))
          && stat.values().size() == 1) {
        String path = exprs.emit(stat.values().get(0));
        // See the comment on the plain-Field case above: `.alloc()` returns `&mut T`, reborrow
        // immutably so this is `Clone`-able when wrapped in a `Shared` future.
        return "match tokio::fs::read_to_string("
            + path
            + ".as_str()"
            + ").await { Ok(_s) => Ok(&*"
            + targetArena
            + ".alloc(_s)), Err(_e) => Err(VajramError::from(_e.to_string())) }";
      }
    }
    throw new IllegalArgumentException("readFileAsString requires exactly one path resolver");
  }

  private String emitCallHttp(
      DependencyInvocation invocation, ExprEmitter exprs, String targetArena) {
    for (DepInputResolver resolver : invocation.resolvers()) {
      if (resolver instanceof DepInputResolver.Stat stat
          && stat.targetInputs().size() == 1
          && "url".equals(stat.targetInputs().get(0))
          && stat.values().size() == 1) {
        String url = exprs.emit(stat.values().get(0)) + ".as_str()";
        String body =
            target == Target.WASM
                ? "crate::keka_rt::fetch_text(" + url + ").await"
                // Some hosts (e.g. api.weather.gov's Akamai edge) reject requests with no
                // User-Agent header ("Access Denied"), unlike browsers which always send one.
                : "async { let _r = reqwest::Client::new().get("
                    + url
                    + ").header(reqwest::header::USER_AGENT, \"keka\").send().await"
                    + ".map_err(|_e| VajramError::from(_e.to_string()))?; "
                    + "_r.text().await.map_err(|_e| VajramError::from(_e.to_string())) }.await";
        return "match "
            + body
            + " { Ok(_s) => Ok(&*"
            + targetArena
            + ".alloc(_s)), Err(_e) => Err(_e) }";
      }
    }
    throw new IllegalArgumentException("callHttp requires exactly one url resolver");
  }

  private String emitConcatStrings(
      DependencyInvocation invocation, ExprEmitter exprs, String targetArena) {
    String strings = null;
    String separator = null;
    for (DepInputResolver resolver : invocation.resolvers()) {
      if (resolver instanceof DepInputResolver.Stat stat) {
        int count = Math.min(stat.targetInputs().size(), stat.values().size());
        for (int i = 0; i < count; i++) {
          if ("strings".equals(stat.targetInputs().get(i))) {
            strings = exprs.emit(stat.values().get(i));
          } else if ("separator".equals(stat.targetInputs().get(i))) {
            separator = exprs.emit(stat.values().get(i));
          }
        }
      }
    }
    if (strings == null || separator == null) {
      throw new IllegalArgumentException(
          "concatStrings requires exactly one strings resolver and one separator resolver");
    }
    return "&*"
        + targetArena
        + ".alloc("
        + strings
        + ".iter().map(|_value| _value.as_str()).collect::<Vec<_>>().join("
        + separator
        + ".as_str()))";
  }

  private @Nullable DepInputResolver findFanned(
      DependencyInvocation invocation, boolean declaredFanout) {
    for (DepInputResolver resolver : invocation.resolvers()) {
      if (resolver.fanout()) {
        return resolver;
      }
    }
    return (declaredFanout || invocation.fanout()) && !invocation.resolvers().isEmpty()
        ? invocation.resolvers().get(0)
        : null;
  }

  private List<String> fieldAssignments(
      DepInputResolver resolver, String calleeName, ExprEmitter exprs, String targetArena) {
    List<String> targets = resolver.targetInputs();
    List<String> values = resolverValueTexts(resolver, exprs);
    if (resolver instanceof DepInputResolver.Stat stat) {
      // An input of a union type takes a variant, converted; a conditional gives the input's type.
      VajramFile callee = symbolTable.lookup(calleeName);
      List<String> converted = new ArrayList<>(values);
      for (int i = 0; callee != null && i < Math.min(targets.size(), stat.values().size()); i++) {
        String target = targets.get(i);
        TypeRef inputType =
            callee.vajram().inputs().stream()
                .filter(input -> input.name().equals(target))
                .map(InputDecl::type)
                .findFirst()
                .orElse(null);
        if (inputType != null) {
          converted.set(i, exprs.emitAs(stat.values().get(i), inputType));
        }
      }
      values = converted;
    }
    List<String> result = new ArrayList<>();
    int n = Math.min(targets.size(), values.size());
    for (int i = 0; i < n; i++) {
      result.add(
          targets.get(i) + ": " + ownedValue(values.get(i), resolver, i, exprs, targetArena));
    }
    return result;
  }

  private List<String> resolverValueTexts(DepInputResolver resolver, ExprEmitter exprs) {
    if (resolver instanceof DepInputResolver.Stat stat) {
      return stat.values().stream().map(exprs::emit).toList();
    } else if (resolver instanceof DepInputResolver.Func func) {
      return List.of(
          "{ " + exprs.emitBlockBody(func.body().statements(), func.body().yield()) + " }");
    }
    throw new IllegalStateException("Unhandled resolver kind: " + resolver.getClass());
  }

  /**
   * Homes a value that's about to cross into a callee's inputs. A bare reference to an input,
   * injection, or non-{@code `local} sibling facet is already a {@code &'a T} tied to (at least)
   * this call's own output arena, so it's a free `Copy` passthrough - safe to hand to a callee
   * expecting a shorter-lived scratch arena's lifetime too, by reference subtyping. Anything else
   * (a `local` facet's owned value, or a freshly computed expression) needs to be homed into
   * whichever arena backs this particular callee invocation.
   */
  private String ownedValue(
      String value, DepInputResolver resolver, int index, ExprEmitter exprs, String targetArena) {
    if (resolver instanceof DepInputResolver.Stat stat
        && stat.values().get(index) instanceof com.flipkart.krystal.keka.rust.ast.Expr.VarUse varUse
        && !exprs.isLocalFacetName(varUse.name())) {
      return value;
    }
    return targetArena + ".alloc(" + value + ")";
  }

  private boolean isCalleeErrable(String vajramName) {
    return symbolTable.isErrableCallee(currentFile, vajramName);
  }
}
