package com.flipkart.krystal.keka.rust.resolve;

import com.flipkart.krystal.keka.rust.ast.Accessor;
import com.flipkart.krystal.keka.rust.ast.ComputedFacet;
import com.flipkart.krystal.keka.rust.ast.DepInputResolver;
import com.flipkart.krystal.keka.rust.ast.Dependency;
import com.flipkart.krystal.keka.rust.ast.DependencyInvocation;
import com.flipkart.krystal.keka.rust.ast.Expr;
import com.flipkart.krystal.keka.rust.ast.Field;
import com.flipkart.krystal.keka.rust.ast.InputDecl;
import com.flipkart.krystal.keka.rust.ast.LogicBlock;
import com.flipkart.krystal.keka.rust.ast.ModelDef;
import com.flipkart.krystal.keka.rust.ast.ModelFile;
import com.flipkart.krystal.keka.rust.ast.OutputBlock;
import com.flipkart.krystal.keka.rust.ast.SourceLocation;
import com.flipkart.krystal.keka.rust.ast.Statement;
import com.flipkart.krystal.keka.rust.ast.TypeRef;
import com.flipkart.krystal.keka.rust.ast.VajramAnnotation;
import com.flipkart.krystal.keka.rust.ast.VajramDef;
import com.flipkart.krystal.keka.rust.ast.VajramFile;
import com.flipkart.krystal.keka.rust.ast.YieldStatement;
import com.flipkart.krystal.keka.rust.diag.Diagnostics;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Turns model methods into ordinary vajrams, so that every later check and the code generator treat
 * them like any other vajram (see "Model methods" in the language spec):
 *
 * <ul>
 *   <li>A method {@code op} of model {@code M} becomes a vajram named {@code M.op} whose first
 *       input is {@code this}: an immutable borrow of the value ({@code this: M}), a mutable borrow
 *       for a method declared {@code *op} ({@code this: *M}), or the value itself for an ending
 *       vajram ({@code this: `own M}). The default end borrows it mutably. Fields read by name
 *       become {@code this.field}.
 *   <li>A call on a value of a model, {@code x.op(a = 1)}, becomes a call of that vajram, {@code
 *       M.op(this = x; a = 1)}. A facet that is a single such call is a dependency, and output
 *       logic that is a single such call delegates, as for any vajram call.
 * </ul>
 *
 * <p>This runs on the parsed sources, before the symbol table is built, since it adds vajrams.
 */
public final class MethodDesugarer {

  /** The name of the value a method is called on. */
  public static final String THIS = "this";

  private final Map<String, ModelDef> models = new HashMap<>();
  private final Diagnostics diagnostics;

  /** Names in scope and their declared types, innermost scope first. */
  private final Deque<Map<String, TypeRef>> scopes = new ArrayDeque<>();

  private SourceLocation location = new SourceLocation("<unknown>", 1, 1);

  private MethodDesugarer(List<ModelFile> modelFiles, Diagnostics diagnostics) {
    this.diagnostics = diagnostics;
    for (ModelFile file : modelFiles) {
      models.putIfAbsent(file.model().name(), file.model());
      if (file.model().isUnion()) {
        for (ModelDef.Variant variant : file.model().variants()) {
          if (variant.isInline()) {
            String name = ModelDef.inlineVariantName(file.model().name(), variant.name());
            models.putIfAbsent(
                name,
                new ModelDef(name, List.of(), variant.fields(), null, variant.location(), false));
          }
        }
      }
    }
  }

  /** Returns {@code files}, rewritten, followed by one vajram for every method with a body. */
  public static List<VajramFile> desugar(
      List<VajramFile> files, List<ModelFile> modelFiles, Diagnostics diagnostics) {
    MethodDesugarer desugarer = new MethodDesugarer(modelFiles, diagnostics);
    List<VajramFile> result = new ArrayList<>();
    for (VajramFile file : files) {
      result.add(desugarer.rewrite(file, null));
    }
    for (ModelFile file : modelFiles) {
      for (ModelDef.Method method : file.model().methods()) {
        if (method.hasBody()) {
          result.add(desugarer.rewrite(methodFile(file, method), file.model()));
        }
      }
    }
    return result;
  }

  /** The vajram a method becomes, before its body is rewritten. */
  private static VajramFile methodFile(ModelFile file, ModelDef.Method method) {
    ModelDef model = file.model();
    VajramDef declared = method.vajram();
    boolean mutable = method.mutableThis();
    List<VajramAnnotation> annotations =
        method.kind() == ModelDef.Method.Kind.ENDING
            ? List.of(new VajramAnnotation(ModelDef.OWN, List.of()))
            : List.of();
    TypeRef thisType = new TypeRef(model.name(), List.of(), false, false, false, false, mutable);
    List<InputDecl> inputs = new ArrayList<>();
    inputs.add(new InputDecl(annotations, thisType, THIS));
    inputs.addAll(declared.inputs());
    VajramDef vajram =
        new VajramDef(
            ModelDef.methodVajramName(model.name(), declared.name()),
            declared.annotations(),
            List.copyOf(inputs),
            declared.outputType(),
            declared.outputAnnotations(),
            declared.callers(),
            declared.injections(),
            declared.computedFacets(),
            declared.outputBlock(),
            declared.location(),
            declared.declaresEffect());
    return new VajramFile(
        file.sourcePath(),
        file.packageSegments(),
        file.packageAnnotations(),
        file.imports(),
        vajram);
  }

  // ---------------------------------------------------------------------------------------------
  // Vajrams

  /** {@code model} is the model whose method {@code file} is, or null. */
  private VajramFile rewrite(VajramFile file, @Nullable ModelDef model) {
    VajramDef vajram = file.vajram();
    location = vajram.location();
    scopes.clear();
    Map<String, TypeRef> names = new LinkedHashMap<>();
    if (model != null) {
      checkFieldNamesFree(model, vajram);
      for (ModelDef.FieldDecl field : model.fields()) {
        names.put(field.name(), field.type());
      }
    }
    for (InputDecl input : vajram.inputs()) {
      names.put(input.name(), input.type());
    }
    for (ComputedFacet facet : vajram.computedFacets()) {
      if (facet instanceof Field field) {
        names.put(field.name(), field.type());
      } else if (facet instanceof Dependency dependency) {
        names.put(dependency.name(), dependency.type());
      }
    }
    scopes.push(names);
    fields = model == null ? Set.of() : fieldNames(model);
    List<ComputedFacet> facets = new ArrayList<>();
    for (ComputedFacet facet : vajram.computedFacets()) {
      facets.add(rewrite(facet));
    }
    OutputBlock output = rewrite(vajram.outputBlock());
    fields = Set.of();
    VajramDef rewritten =
        new VajramDef(
            vajram.name(),
            vajram.annotations(),
            vajram.inputs(),
            vajram.outputType(),
            vajram.outputAnnotations(),
            vajram.callers(),
            vajram.injections(),
            List.copyOf(facets),
            output,
            vajram.location(),
            vajram.declaresEffect());
    return new VajramFile(
        file.sourcePath(),
        file.packageSegments(),
        file.packageAnnotations(),
        file.imports(),
        rewritten);
  }

  /** The model's field names, read by name inside its methods. */
  private Set<String> fields = Set.of();

  /** The inputs of the lambdas being rewritten, innermost first: they shadow the model's fields. */
  private final java.util.ArrayDeque<Set<String>> lambdaInputs = new java.util.ArrayDeque<>();

  private static Set<String> fieldNames(ModelDef model) {
    Set<String> names = new java.util.HashSet<>();
    model.fields().forEach(field -> names.add(field.name()));
    return names;
  }

  /** Inside a method, a field is read by name, so no input, facet or local may hide it. */
  private void checkFieldNamesFree(ModelDef model, VajramDef vajram) {
    Set<String> fieldNames = fieldNames(model);
    String method = vajram.name();
    if (fieldNames.contains(method.substring(method.lastIndexOf('.') + 1))) {
      diagnostics.error(
          vajram.location(),
          "Method '" + method + "' has the name of a field of model '" + model.name() + "'");
    }
    List<String> declared = new ArrayList<>();
    vajram.inputs().forEach(input -> declared.add(input.name()));
    vajram.computedFacets().forEach(facet -> declared.add(facet.name()));
    if (vajram.outputBlock() instanceof OutputBlock.Logic logic) {
      ExprWalker.walkStatements(
          logic.body(),
          statement -> {
            if (statement instanceof Statement.Assign assign) {
              declared.add(assign.decl().name());
            }
          });
    }
    for (String name : declared) {
      if (fieldNames.contains(name)) {
        diagnostics.error(
            vajram.location(),
            "'"
                + name
                + "' in method '"
                + method
                + "' hides the field of the same name: fields are read by name inside an"
                + " method, so choose another name");
      }
    }
  }

  private ComputedFacet rewrite(ComputedFacet facet) {
    if (facet instanceof Field field) {
      Expr value = rewrite(field.value());
      DependencyInvocation invocation = asInvocation(value, field.location());
      if (invocation != null && !field.fanout()) {
        return new Dependency(
            field.annotations(), field.type(), false, field.name(), invocation, field.location());
      }
      return new Field(
          field.annotations(), field.type(), field.fanout(), field.name(), value, field.location());
    }
    Dependency dependency = (Dependency) facet;
    return new Dependency(
        dependency.annotations(),
        dependency.type(),
        dependency.fanout(),
        dependency.name(),
        rewrite(dependency.invocation()),
        dependency.location());
  }

  private OutputBlock rewrite(OutputBlock output) {
    if (output instanceof OutputBlock.Delegate delegate) {
      return new OutputBlock.Delegate(rewrite(delegate.invocation()));
    }
    OutputBlock.Logic logic = (OutputBlock.Logic) output;
    LogicBlock body = rewrite(logic.body());
    // A single vajram call written as the output delegates to it, as `{ f(...) }` does.
    if (logic.annotations().isEmpty()
        && !logic.soon()
        && !logic.later()
        && body.statements().isEmpty()
        && body.yield() != null
        && body.yield().values().size() == 1) {
      DependencyInvocation invocation = asInvocation(body.yield().values().get(0), location);
      if (invocation != null) {
        return new OutputBlock.Delegate(invocation);
      }
    }
    return new OutputBlock.Logic(logic.annotations(), logic.soon(), logic.later(), body);
  }

  private DependencyInvocation rewrite(DependencyInvocation invocation) {
    List<DepInputResolver> resolvers = new ArrayList<>();
    for (DepInputResolver resolver : invocation.resolvers()) {
      if (resolver instanceof DepInputResolver.Stat stat) {
        resolvers.add(
            new DepInputResolver.Stat(
                stat.targetInputs(),
                stat.fanout(),
                stat.values().stream().map(this::rewrite).toList(),
                stat.mutableBorrows()));
      } else {
        DepInputResolver.Func func = (DepInputResolver.Func) resolver;
        resolvers.add(
            new DepInputResolver.Func(func.targetInputs(), func.fanout(), rewrite(func.body())));
      }
    }
    return new DependencyInvocation(
        invocation.fanout(),
        invocation.vajramName(),
        List.copyOf(resolvers),
        invocation.errableFallback() == null
            ? null
            : (Expr.Call) rewrite(invocation.errableFallback()),
        invocation.extraAnnotatedBlocks().stream()
            .map(
                block ->
                    new DependencyInvocation.AnnotatedBlock(
                        block.annotations(), rewrite(block.block())))
            .toList(),
        invocation.location());
  }

  /**
   * A single call of a method, already rewritten to {@code M.op(this = x; ...)}, as a dependency
   * invocation; null for anything else.
   */
  private @Nullable DependencyInvocation asInvocation(Expr value, SourceLocation at) {
    if (!(value instanceof Expr.FuncChain chain)
        || chain.calls().size() != 1
        || !isMethodCall(chain.calls().get(0))) {
      return null;
    }
    Expr.Call call = chain.calls().get(0);
    List<DepInputResolver> resolvers = new ArrayList<>();
    ModelDef.Method method = methodOf(call.name());
    for (int index = 0; index < call.args().size(); index++) {
      String input = call.named() ? call.argNames().get(index) : positionalName(call, index);
      boolean mutable = index == 0 && method != null && method.mutableThis();
      resolvers.add(
          new DepInputResolver.Stat(
              List.of(input), false, List.of(call.args().get(index)), List.of(mutable)));
    }
    return new DependencyInvocation(
        false, call.name(), List.copyOf(resolvers), null, List.of(), at);
  }

  /** The input an argument of a positional method call binds to. */
  private String positionalName(Expr.Call call, int index) {
    ModelDef.Method method = methodOf(call.name());
    if (index == 0 || method == null) {
      return THIS;
    }
    List<InputDecl> inputs = method.vajram().inputs();
    return index - 1 < inputs.size() ? inputs.get(index - 1).name() : "_" + index;
  }

  private boolean isMethodCall(Expr.Call call) {
    return methodOf(call.name()) != null;
  }

  private ModelDef.@Nullable Method methodOf(String vajramName) {
    int dot = vajramName.lastIndexOf('.');
    if (dot < 0) {
      return null;
    }
    ModelDef model = models.get(vajramName.substring(0, dot));
    return model == null ? null : model.method(vajramName.substring(dot + 1));
  }

  // ---------------------------------------------------------------------------------------------
  // Blocks and expressions

  private LogicBlock rewrite(LogicBlock block) {
    scopes.push(new HashMap<>());
    List<Statement> statements = new ArrayList<>();
    for (Statement statement : block.statements()) {
      if (statement instanceof Statement.Assign assign) {
        Expr value = rewrite(assign.value());
        scopes.peek().put(assign.decl().name(), assign.decl().type());
        statements.add(new Statement.Assign(assign.decl(), value));
      } else if (statement instanceof Statement.Expression expression) {
        statements.add(new Statement.Expression(rewrite(expression.value())));
      } else if (statement instanceof Statement.Fail fail) {
        statements.add(new Statement.Fail(rewrite(fail.value())));
      }
    }
    YieldStatement yield =
        block.yield() == null
            ? null
            : new YieldStatement(block.yield().values().stream().map(this::rewrite).toList());
    scopes.pop();
    return new LogicBlock(List.copyOf(statements), yield);
  }

  private Expr rewrite(Expr expr) {
    if (expr instanceof Expr.VarUse use) {
      if (fields.contains(use.name())
          && lookup(use.name(), true) == null
          && lambdaInputs.stream().noneMatch(inputs -> inputs.contains(use.name()))) {
        if (use.errableSuffix()) {
          diagnostics.error(
              location,
              "Reading field '"
                  + use.name()
                  + "' as '"
                  + use.name()
                  + "?' inside a method is not supported yet: bind 'this."
                  + use.name()
                  + "' to a local first");
        }
        return new Expr.MemberAccess(new Expr.VarUse(THIS, false), Accessor.DOT, use.name());
      }
      return use;
    } else if (expr instanceof Expr.Array array) {
      return new Expr.Array(array.elements().stream().map(this::rewrite).toList());
    } else if (expr instanceof Expr.Not not) {
      return new Expr.Not(rewrite(not.operand()));
    } else if (expr instanceof Expr.Neg neg) {
      return new Expr.Neg(rewrite(neg.operand()));
    } else if (expr instanceof Expr.Lambda lambda) {
      lambdaInputs.push(
          lambda.inputs().stream()
              .map(Expr.Lambda.Input::name)
              .collect(java.util.stream.Collectors.toSet()));
      try {
        return new Expr.Lambda(
            lambda.inputs(),
            lambda.output(),
            lambda.mutating(),
            rewrite(lambda.body()),
            lambda.blockBody());
      } finally {
        lambdaInputs.pop();
      }
    } else if (expr instanceof Expr.BinaryOp binary) {
      return new Expr.BinaryOp(rewrite(binary.left()), binary.operator(), rewrite(binary.right()));
    } else if (expr instanceof Expr.MethodRef reference) {
      return new Expr.MethodRef(rewrite(reference.target()), reference.member());
    } else if (expr instanceof Expr.MemberAccess access) {
      return new Expr.MemberAccess(rewrite(access.target()), access.accessor(), access.member());
    } else if (expr instanceof Expr.ChainedCall chained) {
      return rewriteChainedCall(chained);
    } else if (expr instanceof Expr.FuncChain chain) {
      return new Expr.FuncChain(
          chain.calls().stream().map(call -> (Expr.Call) rewrite(call)).toList(),
          chain.connectors());
    } else if (expr instanceof Expr.Call call) {
      return new Expr.Call(
          call.name(),
          call.args().stream().map(this::rewrite).toList(),
          call.isNew(),
          call.isSpecial(),
          call.argNames());
    } else if (expr instanceof Expr.NewModel newModel) {
      return new Expr.NewModel(
          newModel.name(),
          newModel.arguments().stream()
              .map(
                  argument ->
                      new Expr.NewModel.Argument(argument.name(), rewrite(argument.value())))
              .toList());
    } else if (expr instanceof Expr.If conditional) {
      return rewriteIf(conditional);
    } else if (expr instanceof Expr.IsTest test) {
      return new Expr.IsTest(
          rewrite(test.subject()), test.variant(), test.binding(), test.negated());
    }
    return expr;
  }

  private Expr rewriteIf(Expr.If conditional) {
    List<Expr.IfArm> arms = new ArrayList<>();
    for (Expr.IfArm arm : conditional.arms()) {
      Map<String, TypeRef> bound = new HashMap<>();
      if (arm.binding() != null && arm.variant() != null) {
        bound.put(arm.binding(), TypeRef.simple(arm.variant()));
      }
      scopes.push(bound);
      LogicBlock block = rewrite(arm.block());
      scopes.pop();
      arms.add(
          new Expr.IfArm(
              arm.test() == null ? null : rewrite(arm.test()),
              arm.variant(),
              arm.binding(),
              block,
              arm.kind()));
    }
    return new Expr.If(
        conditional.subject() == null ? null : rewrite(conditional.subject()),
        conditional.operator(),
        conditional.negated(),
        List.copyOf(arms),
        conditional.elseBlock() == null ? null : rewrite(conditional.elseBlock()),
        conditional.subjectName());
  }

  /**
   * {@code x.op(args).rest} on a value of a model becomes {@code M.op(this = x; args).rest}. On a
   * value of a model, {@code .f(...)} is always a method: a model has no other methods.
   */
  private Expr rewriteChainedCall(Expr.ChainedCall chained) {
    Expr target = rewrite(chained.target());
    TypeRef type = typeOf(chained.target());
    ModelDef model = type == null ? null : models.get(type.name());
    Expr.FuncChain chain = chained.call();
    boolean modelReceiver =
        model != null
            && !type.errable()
            && (chained.accessor() == Accessor.DOT || chained.accessor() == Accessor.DOT_MUTABLE);
    if (!modelReceiver) {
      if (chained.accessor() == Accessor.DOT_MUTABLE) {
        diagnostics.error(
            location,
            "'.*' calls a model's method that mutates its value, but the value it is written"
                + " on is not a model's");
      }
      return new Expr.ChainedCall(target, chained.accessor(), (Expr.FuncChain) rewrite(chain));
    }
    Expr.Call first = chain.calls().get(0);
    Expr.Call call = methodCall(model, first, target, chained.accessor());
    Expr result = new Expr.FuncChain(List.of(call), List.of());
    if (chain.calls().size() == 1) {
      return result;
    }
    // The rest of the chain continues off the method's output.
    Expr.FuncChain rest =
        new Expr.FuncChain(
            chain.calls().subList(1, chain.calls().size()),
            chain.connectors().subList(1, chain.connectors().size()));
    return rewriteChainedCall(new Expr.ChainedCall(result, chain.connectors().get(0), rest));
  }

  private Expr.Call methodCall(
      ModelDef model, Expr.Call written, Expr receiver, Accessor accessor) {
    Expr.Call call = (Expr.Call) rewrite(written);
    ModelDef.Method method = model.method(call.name());
    String vajramName = ModelDef.methodVajramName(model.name(), call.name());
    if (method == null || method.kind() == ModelDef.Method.Kind.DEFAULT_END) {
      diagnostics.error(
          location,
          "Model '"
              + model.name()
              + "' has no method '"
              + call.name()
              + "': on a value of a model, '.name(...)' calls one of the model's methods");
    } else if (!method.hasBody()) {
      diagnostics.error(
          location,
          "Method '"
              + vajramName
              + "' has no body: calling it needs dispatch to the model's implementations, which"
              + " is not supported yet");
    } else if (method.mutableThis() && accessor != Accessor.DOT_MUTABLE) {
      diagnostics.error(
          location,
          "Method '"
              + vajramName
              + "' mutates its value: write '.*"
              + call.name()
              + "(...)' so the change is visible at the call site");
    } else if (!method.mutableThis() && accessor == Accessor.DOT_MUTABLE) {
      diagnostics.error(
          location,
          "'.*' lends the value as a mutable borrow, but method '"
              + vajramName
              + "' is not declared '*"
              + call.name()
              + "': it does not mutate its value");
    }
    List<Expr> args = new ArrayList<>();
    args.add(receiver);
    args.addAll(call.args());
    List<String> argNames = new ArrayList<>();
    boolean positional =
        method != null && VajramAnnotation.has(method.vajram().annotations(), "bindInputsBy");
    if (!positional) {
      argNames.add(THIS);
      argNames.addAll(call.argNames());
      if (!call.named() && !call.args().isEmpty()) {
        diagnostics.error(
            location,
            "Method '"
                + vajramName
                + "' binds its inputs by name: write '"
                + call.name()
                + "(name = value; ...)'");
      }
    }
    return new Expr.Call(vajramName, List.copyOf(args), false, false, List.copyOf(argNames));
  }

  /** The declared type of a name, or of a field read through one; null when not known. */
  private @Nullable TypeRef typeOf(Expr expr) {
    if (expr instanceof Expr.VarUse use) {
      TypeRef type = lookup(use.name(), false);
      if (type == null && fields.contains(use.name())) {
        return null;
      }
      return type;
    }
    if (expr instanceof Expr.MemberAccess access && access.accessor() == Accessor.DOT) {
      TypeRef target = typeOf(access.target());
      ModelDef model = target == null ? null : models.get(target.name());
      if (model == null) {
        return null;
      }
      for (ModelDef.FieldDecl field : model.fields()) {
        if (field.name().equals(access.member())) {
          return field.type();
        }
      }
      return null;
    }
    if (expr instanceof Expr.FuncChain chain && chain.calls().size() == 1) {
      ModelDef.Method method = methodOf(chain.calls().get(0).name());
      return method == null ? null : method.vajram().outputType();
    }
    return null;
  }

  /**
   * The declared type of {@code name}. With {@code localsOnly}, only names declared in the method
   * itself count (not the model's fields, which are in the outermost scope).
   */
  private @Nullable TypeRef lookup(String name, boolean localsOnly) {
    int index = 0;
    int last = scopes.size() - 1;
    for (Map<String, TypeRef> scope : scopes) {
      if (scope.containsKey(name)) {
        if (localsOnly && index == last && fields.contains(name)) {
          return null;
        }
        return scope.get(name);
      }
      index++;
    }
    return null;
  }
}
