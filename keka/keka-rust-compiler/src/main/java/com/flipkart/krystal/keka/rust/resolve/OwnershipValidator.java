package com.flipkart.krystal.keka.rust.resolve;

import com.flipkart.krystal.keka.rust.ast.ComputedFacet;
import com.flipkart.krystal.keka.rust.ast.DepInputResolver;
import com.flipkart.krystal.keka.rust.ast.Dependency;
import com.flipkart.krystal.keka.rust.ast.DependencyInvocation;
import com.flipkart.krystal.keka.rust.ast.Expr;
import com.flipkart.krystal.keka.rust.ast.Field;
import com.flipkart.krystal.keka.rust.ast.InputDecl;
import com.flipkart.krystal.keka.rust.ast.LogicBlock;
import com.flipkart.krystal.keka.rust.ast.ModelDef;
import com.flipkart.krystal.keka.rust.ast.OutputBlock;
import com.flipkart.krystal.keka.rust.ast.SourceLocation;
import com.flipkart.krystal.keka.rust.ast.Statement;
import com.flipkart.krystal.keka.rust.ast.TypeRef;
import com.flipkart.krystal.keka.rust.ast.VajramAnnotation;
import com.flipkart.krystal.keka.rust.ast.VajramDef;
import com.flipkart.krystal.keka.rust.ast.VajramFile;
import com.flipkart.krystal.keka.rust.diag.Diagnostics;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Checks borrows and ownership within each vajram (see "Memory model" and "Explicit end" in the
 * language spec):
 *
 * <ul>
 *   <li>A mutable borrow is marked at the call site ({@code x = *name}, {@code x.*op()}), only for
 *       an input declared {@code *T}, and only of a value declared {@code *T}.
 *   <li>A call that receives a mutable borrow of a value cannot run concurrently, in the facet
 *       graph, with anything else that uses that value.
 *   <li>{@code `own} is written only on object types.
 *   <li>Every {@code `explicitEnd(Must)} value the vajram owns is ended by one of its model's
 *       ending vajrams or moved - into an {@code `own} input, into a model, or returned - exactly
 *       once, after every other use of it, and in the same way on every branch.
 *   <li>A value ended explicitly (passed as the {@code this} of an ending vajram) is one the vajram
 *       owns, and that is its last use.
 * </ul>
 */
final class OwnershipValidator {

  /** The name used for the output block when it acts as a user of a value. */
  private static final String OUTPUT = "<output>";

  private final VajramDef vajram;
  private final SymbolTable table;
  private final Diagnostics diagnostics;

  /** Every input and facet of the vajram, by name, with its declared type. */
  private final Map<String, TypeRef> declaredTypes = new LinkedHashMap<>();

  private final Map<String, ComputedFacet> facets = new LinkedHashMap<>();

  /** The names (inputs and facets) each facet - and {@link #OUTPUT} - reads. */
  private final Map<String, Set<String>> uses = new HashMap<>();

  /**
   * Values whose ownership is tracked - those that must be ended explicitly, and those this vajram
   * ends explicitly - that this vajram owns, and those it only borrows.
   */
  private final Set<String> owners = new LinkedHashSet<>();

  private final Set<String> borrowed = new LinkedHashSet<>();

  /**
   * The {@code this} of an ending vajram: the vajram ends that value, so it need not end or move it
   * again.
   */
  private final Set<String> endedHere = new LinkedHashSet<>();

  /** Names passed as the {@code this} of an ending vajram: values this vajram ends explicitly. */
  private final Set<String> endedExplicitly = new LinkedHashSet<>();

  /** Who ends or moves each tracked value, in source order. */
  private final Map<String, List<Move>> moves = new LinkedHashMap<>();

  private record Move(String user, SourceLocation location) {}

  private OwnershipValidator(VajramDef vajram, SymbolTable table, Diagnostics diagnostics) {
    this.vajram = vajram;
    this.table = table;
    this.diagnostics = diagnostics;
  }

  static void validate(List<VajramFile> files, SymbolTable table, Diagnostics diagnostics) {
    for (VajramFile file : files) {
      new OwnershipValidator(file.vajram(), table, diagnostics).validate();
    }
  }

  private void validate() {
    collectExplicitEnds();
    collectDeclarations();
    for (ComputedFacet facet : vajram.computedFacets()) {
      if (facet instanceof Dependency dependency) {
        checkInvocation(dependency.name(), dependency.invocation(), isFanout(dependency));
        collectModelMoves(dependency.name(), dependency.location());
      } else if (facet instanceof Field field) {
        collectFieldOwnership(field);
        collectModelMoves(field.name(), field.location());
      }
    }
    collectOutputMoves();
    checkMustConsume();
  }

  /** Values passed as the {@code this} of an ending vajram, by a facet or a delegated output. */
  private void collectExplicitEnds() {
    List<DependencyInvocation> invocations = new ArrayList<>();
    for (ComputedFacet facet : vajram.computedFacets()) {
      if (facet instanceof Dependency dependency) {
        invocations.add(dependency.invocation());
      }
    }
    if (vajram.outputBlock() instanceof OutputBlock.Delegate delegate) {
      invocations.add(delegate.invocation());
    }
    for (DependencyInvocation invocation : invocations) {
      ModelDef.Method method = table.method(invocation.vajramName());
      if (method == null || method.kind() != ModelDef.Method.Kind.ENDING) {
        continue;
      }
      for (DepInputResolver resolver : invocation.resolvers()) {
        if (resolver instanceof DepInputResolver.Stat stat
            && stat.targetInputs().equals(List.of(MethodDesugarer.THIS))
            && stat.values().size() == 1
            && stat.values().get(0) instanceof Expr.VarUse use) {
          endedExplicitly.add(use.name());
        }
      }
    }
    ModelDef.Method self = table.method(vajram.name());
    if (self != null && self.kind() == ModelDef.Method.Kind.ENDING) {
      endedHere.add(MethodDesugarer.THIS);
    }
  }

  private void collectDeclarations() {
    for (InputDecl input : vajram.inputs()) {
      declaredTypes.put(input.name(), input.type());
      boolean own = VajramAnnotation.has(input.annotations(), ModelDef.OWN);
      checkOwnPlacement(own, input.type(), "input '" + input.name() + "'", vajram.location());
      if (isTracked(input.name(), input.type())) {
        (own ? owners : borrowed).add(input.name());
      }
    }
    for (ComputedFacet facet : vajram.computedFacets()) {
      Set<String> read = new LinkedHashSet<>();
      if (facet instanceof Field field) {
        facets.put(field.name(), field);
        declaredTypes.put(field.name(), field.type());
        ExprWalker.walk(field.value(), expr -> collectName(expr, read));
        uses.put(field.name(), read);
      } else if (facet instanceof Dependency dependency) {
        facets.put(dependency.name(), dependency);
        declaredTypes.put(dependency.name(), dependency.type());
        ExprWalker.walk(dependency.invocation(), expr -> collectName(expr, read));
        uses.put(dependency.name(), read);
        if (isTracked(dependency.name(), dependency.type())) {
          if (isFanout(dependency) && mustEnd(dependency.type())) {
            diagnostics.error(
                dependency.location(),
                "Fanout dependency '"
                    + dependency.name()
                    + "' would hold many values that must be ended explicitly: containers of such"
                    + " values are not supported yet");
          } else {
            // A vajram's output always transfers ownership to its caller.
            owners.add(dependency.name());
          }
        }
      }
    }
    Set<String> outputRead = new LinkedHashSet<>();
    if (vajram.outputBlock() instanceof OutputBlock.Logic logic) {
      ExprWalker.walk(logic.body(), expr -> collectName(expr, outputRead));
    } else if (vajram.outputBlock() instanceof OutputBlock.Delegate delegate) {
      ExprWalker.walk(delegate.invocation(), expr -> collectName(expr, outputRead));
    }
    uses.put(OUTPUT, outputRead);
  }

  private void collectName(Expr expr, Set<String> into) {
    if (expr instanceof Expr.VarUse use) {
      into.add(use.name());
    }
  }

  // ---------------------------------------------------------------------------------------------
  // Borrows at call sites

  private void checkInvocation(String user, DependencyInvocation invocation, boolean fanout) {
    VajramFile callee = table.lookup(invocation.vajramName());
    if (callee == null) {
      return; // system vajrams take plain (immutable) inputs
    }
    Map<String, InputDecl> calleeInputs = new HashMap<>();
    callee.vajram().inputs().forEach(input -> calleeInputs.put(input.name(), input));
    for (DepInputResolver resolver : invocation.resolvers()) {
      List<String> targets = resolver.targetInputs();
      for (int index = 0; index < targets.size(); index++) {
        InputDecl input = calleeInputs.get(targets.get(index));
        if (input == null) {
          continue;
        }
        boolean own = VajramAnnotation.has(input.annotations(), ModelDef.OWN);
        boolean mutableBorrow = input.type().mutable() && !own;
        if (resolver instanceof DepInputResolver.Func) {
          if (mutableBorrow) {
            diagnostics.error(
                invocation.location(),
                "Input '"
                    + input.name()
                    + "' of '"
                    + invocation.vajramName()
                    + "' is a mutable borrow: resolve it with '*name' naming a mutable value");
          }
          continue;
        }
        DepInputResolver.Stat stat = (DepInputResolver.Stat) resolver;
        if (stat.values().size() != targets.size()) {
          continue;
        }
        Expr value = stat.values().get(index);
        boolean marked = stat.isMutableBorrow(index);
        if (mutableBorrow && !marked && value instanceof Expr.Lambda) {
          // A lambda written at the call is a new value, passed as it is (no lend to mark).
          continue;
        }
        if (mutableBorrow && !marked) {
          diagnostics.error(
              invocation.location(),
              "Input '"
                  + input.name()
                  + "' of '"
                  + invocation.vajramName()
                  + "' is a mutable borrow: write '*"
                  + describe(value)
                  + "' at the call site so the possible change is visible");
        } else if (marked && !mutableBorrow) {
          diagnostics.error(
              invocation.location(),
              "'*' lends a mutable borrow, but input '"
                  + input.name()
                  + "' of '"
                  + invocation.vajramName()
                  + "' is not declared '*"
                  + input.type().name()
                  + "'");
        } else if (marked) {
          checkMutableLend(user, value, fanout || stat.fanout(), invocation.location());
        }
        if (own && value instanceof Expr.VarUse use && isTracked(use.name())) {
          recordMove(use.name(), user, invocation.location());
        }
      }
    }
  }

  private void checkMutableLend(String user, Expr value, boolean fanout, SourceLocation location) {
    if (fanout) {
      diagnostics.error(
          location,
          "A mutable borrow cannot be lent to a fanout: the fanned calls run concurrently");
      return;
    }
    if (!(value instanceof Expr.VarUse use)) {
      diagnostics.error(location, "Only a named value can be lent as a mutable borrow ('*name')");
      return;
    }
    TypeRef type = declaredTypes.get(use.name());
    if (type == null || !type.mutable()) {
      diagnostics.error(
          location,
          "'"
              + use.name()
              + "' is not mutable, so it cannot be lent as a mutable borrow - declare it '"
              + use.name()
              + ": *"
              + (type == null ? "T" : type.name())
              + "'");
      return;
    }
    // Nothing else may use the value while the borrow is live: every other user must be ordered
    // before or after this call in the facet graph.
    if (OUTPUT.equals(user)) {
      return;
    }
    for (Map.Entry<String, Set<String>> other : uses.entrySet()) {
      String otherUser = other.getKey();
      if (otherUser.equals(user)
          || otherUser.equals(OUTPUT)
          || otherUser.equals(use.name())
          || !other.getValue().contains(use.name())) {
        continue;
      }
      if (!reaches(user, otherUser) && !reaches(otherUser, user)) {
        diagnostics.error(
            location,
            "'"
                + user
                + "' lends '"
                + use.name()
                + "' as a mutable borrow while '"
                + otherUser
                + "' also uses it, and the two can run concurrently - order them with a"
                + " dependency between them");
      }
    }
  }

  // ---------------------------------------------------------------------------------------------
  // Ending and moving values

  private void checkOwnPlacement(boolean own, TypeRef type, String what, SourceLocation location) {
    ModelDef model = table.model(type.name());
    if (own && (model == null || !model.isObject())) {
      diagnostics.error(
          location,
          "`own on "
              + what
              + " has no effect: '"
              + type.name()
              + "' is not an object model, and only objects have owners");
    }
  }

  private void collectFieldOwnership(Field field) {
    boolean own = VajramAnnotation.has(field.annotations(), ModelDef.OWN);
    checkOwnPlacement(own, field.type(), "facet '" + field.name() + "'", field.location());
    if (!isTracked(field.name(), field.type())) {
      return;
    }
    Expr value = field.value();
    if (value instanceof Expr.VarUse source) {
      if (own) {
        recordMove(source.name(), field.name(), field.location());
        owners.add(field.name());
      } else {
        borrowed.add(field.name()); // an alias: the source stays the owner
      }
    } else if (value instanceof Expr.NewModel
        || (value instanceof Expr.Call call && call.isNew())) {
      owners.add(field.name());
    } else if (mustEnd(field.type())) {
      diagnostics.error(
          field.location(),
          "Facet '"
              + field.name()
              + "' must be ended explicitly, so it must be created with 'new', returned by a"
              + " vajram, or bound from another variable");
    } else {
      borrowed.add(field.name()); // read out of another value, which still holds it
    }
  }

  /** Putting a tracked value into a model's field moves it into the model. */
  private void collectModelMoves(String user, SourceLocation location) {
    ComputedFacet facet = facets.get(user);
    if (facet instanceof Field field) {
      ExprWalker.walk(field.value(), expr -> recordModelMove(expr, user, location));
    } else if (facet instanceof Dependency dependency) {
      ExprWalker.walk(dependency.invocation(), expr -> recordModelMove(expr, user, location));
    }
  }

  private void recordModelMove(Expr expr, String user, SourceLocation location) {
    if (!(expr instanceof Expr.NewModel newModel)) {
      return;
    }
    ModelDef model = table.model(newModel.name());
    if (model == null) {
      return;
    }
    for (Expr.NewModel.Argument argument : newModel.arguments()) {
      for (ModelDef.FieldDecl field : model.fields()) {
        if (field.name().equals(argument.name())
            && argument.value() instanceof Expr.VarUse use
            && isTracked(use.name())) {
          recordMove(use.name(), user, location);
        }
      }
    }
  }

  /**
   * The output block moves what it returns, what it puts into a model, and what an {@code `own}
   * local takes over (which the block must then end or move in turn). Every branch of an {@code if}
   * must move a value that must be ended explicitly in the same way.
   */
  private void collectOutputMoves() {
    if (vajram.outputBlock() instanceof OutputBlock.Delegate delegate) {
      checkInvocation(OUTPUT, delegate.invocation(), delegate.invocation().fanout());
      ExprWalker.walk(
          delegate.invocation(),
          expr -> recordModelMove(expr, OUTPUT, delegate.invocation().location()));
      return;
    }
    OutputBlock.Logic logic = (OutputBlock.Logic) vajram.outputBlock();
    SourceLocation location = vajram.location();
    Map<String, TypeRef> ownLocals = new LinkedHashMap<>();
    ExprWalker.walkStatements(
        logic.body(),
        statement -> {
          if (statement instanceof Statement.Assign assign) {
            InputDecl local = assign.decl();
            boolean own = VajramAnnotation.has(local.annotations(), ModelDef.OWN);
            checkOwnPlacement(own, local.type(), "local '" + local.name() + "'", location);
            if (own && assign.value() instanceof Expr.VarUse) {
              ownLocals.put(local.name(), local.type());
            }
          }
        });
    ownLocals.forEach(declaredTypes::putIfAbsent);
    Set<String> tracked = new LinkedHashSet<>(owners);
    tracked.addAll(borrowed);
    for (String name : tracked) {
      if (ownLocals.containsKey(name)) {
        continue;
      }
      int count = movesIn(name, logic.body(), true, location);
      for (int i = 0; i < count; i++) {
        recordMove(name, OUTPUT, location);
      }
    }
    ownLocals.forEach(
        (local, type) -> {
          int count = movesIn(local, logic.body(), true, location);
          if (count == 0 && mustEnd(type)) {
            diagnostics.error(
                location,
                "Local '"
                    + local
                    + "' in '"
                    + vajram.name()
                    + "' must be ended explicitly, but is never ended or moved: return it or put"
                    + " it into a model");
          } else if (count > 1) {
            diagnostics.error(location, "Local '" + local + "' is ended or moved more than once");
          }
        });
  }

  /** How many times {@code block} moves {@code name}; {@code output}: its value is the output. */
  private int movesIn(String name, LogicBlock block, boolean output, SourceLocation location) {
    int count = 0;
    for (Statement statement : block.statements()) {
      if (statement instanceof Statement.Assign assign) {
        count += movesIn(name, assign.value(), false, location);
        if (VajramAnnotation.has(assign.decl().annotations(), ModelDef.OWN)
            && assign.value() instanceof Expr.VarUse use
            && use.name().equals(name)) {
          count++;
        }
      } else if (statement instanceof Statement.Expression expression) {
        count += movesIn(name, expression.value(), false, location);
      } else if (statement instanceof Statement.Fail fail) {
        count += movesIn(name, fail.value(), false, location);
      }
    }
    if (block.yield() != null) {
      for (Expr value : block.yield().values()) {
        count += movesIn(name, value, output, location);
      }
    }
    return count;
  }

  private int movesIn(String name, Expr expr, boolean output, SourceLocation location) {
    if (expr instanceof Expr.VarUse use) {
      return output && use.name().equals(name) && isObject(vajram.outputType()) ? 1 : 0;
    }
    if (expr instanceof Expr.If conditional) {
      int count =
          conditional.subject() == null ? 0 : movesIn(name, conditional.subject(), false, location);
      List<Integer> branches = new ArrayList<>();
      for (Expr.IfArm arm : conditional.arms()) {
        if (arm.test() != null) {
          count += movesIn(name, arm.test(), false, location);
        }
        branches.add(movesIn(name, arm.block(), output, location));
      }
      branches.add(
          conditional.elseBlock() == null
              ? 0
              : movesIn(name, conditional.elseBlock(), output, location));
      if (conditional.elseBlock() == null) {
        branches.remove(branches.size() - 1); // an exhaustive `isa` test has no else
      }
      int most = branches.stream().mapToInt(Integer::intValue).max().orElse(0);
      int least = branches.stream().mapToInt(Integer::intValue).min().orElse(0);
      if (most != least && mustEnd(declaredTypes.get(name))) {
        diagnostics.error(
            location,
            "'"
                + name
                + "' must be ended explicitly, but is ended or moved on only some branches of an"
                + " 'if': every branch must leave it in the same state");
      }
      return count + most;
    }
    if (expr instanceof Expr.NewModel newModel) {
      ModelDef model = table.model(newModel.name());
      int count = 0;
      for (Expr.NewModel.Argument argument : newModel.arguments()) {
        if (argument.value() instanceof Expr.VarUse use
            && use.name().equals(name)
            && model != null
            && model.fields().stream().anyMatch(field -> field.name().equals(argument.name()))) {
          count++;
        } else {
          count += movesIn(name, argument.value(), false, location);
        }
      }
      return count;
    }
    int count = 0;
    for (Expr child : children(expr)) {
      count += movesIn(name, child, false, location);
    }
    return count;
  }

  /** The direct sub-expressions of {@code expr}, other than those of an {@code if}. */
  private static List<Expr> children(Expr expr) {
    List<Expr> result = new ArrayList<>();
    if (expr instanceof Expr.Array array) {
      result.addAll(array.elements());
    } else if (expr instanceof Expr.Not not) {
      result.add(not.operand());
    } else if (expr instanceof Expr.Neg neg) {
      result.add(neg.operand());
    } else if (expr instanceof Expr.BinaryOp binary) {
      result.add(binary.left());
      result.add(binary.right());
    } else if (expr instanceof Expr.MethodRef reference) {
      result.add(reference.target());
    } else if (expr instanceof Expr.MemberAccess access) {
      result.add(access.target());
    } else if (expr instanceof Expr.ChainedCall chained) {
      result.add(chained.target());
      result.add(chained.call());
    } else if (expr instanceof Expr.FuncChain chain) {
      result.addAll(chain.calls());
    } else if (expr instanceof Expr.Call call) {
      result.addAll(call.args());
    } else if (expr instanceof Expr.IsTest test) {
      result.add(test.subject());
    }
    return result;
  }

  private void recordMove(String name, String user, SourceLocation location) {
    moves.computeIfAbsent(name, key -> new ArrayList<>()).add(new Move(user, location));
  }

  private void checkMustConsume() {
    for (String name : borrowed) {
      for (Move move : moves.getOrDefault(name, List.of())) {
        diagnostics.error(
            move.location(),
            "'"
                + name
                + "' is borrowed, so it cannot be ended or moved: only its owner can"
                + (declaredTypes.containsKey(name) && isInput(name)
                    ? " - declare the input `own to take it over"
                    : " - bind it with `own to take it over"));
      }
    }
    for (String name : owners) {
      List<Move> consumedBy = moves.getOrDefault(name, List.of());
      String type = declaredTypes.containsKey(name) ? declaredTypes.get(name).name() : "";
      if (consumedBy.isEmpty()) {
        if (endedHere.contains(name) || !mustEnd(declaredTypes.get(name))) {
          continue;
        }
        diagnostics.error(
            locationOf(name),
            "'"
                + name
                + "' ("
                + type
                + ") must be ended explicitly, but is never ended or moved in '"
                + vajram.name()
                + "': call one of its ending vajrams, pass it to a vajram that takes it with"
                + " `own, put it into a model, or return it");
        continue;
      }
      if (consumedBy.size() > 1) {
        diagnostics.error(
            consumedBy.get(1).location(),
            "'"
                + name
                + "' is ended or moved more than once (by '"
                + describeUser(consumedBy.get(0).user())
                + "' and '"
                + describeUser(consumedBy.get(1).user())
                + "')");
        continue;
      }
      checkConsumedLast(name, consumedBy.get(0));
    }
  }

  /** Every other use of {@code name} must complete before the facet that consumes it runs. */
  private void checkConsumedLast(String name, Move move) {
    String consumer = move.user();
    if (OUTPUT.equals(consumer)) {
      return; // the output block runs after every facet
    }
    if (facets.get(consumer) instanceof Dependency dependency
        && !dependency.invocation().extraAnnotatedBlocks().isEmpty()) {
      diagnostics.error(
          move.location(),
          "'"
              + consumer
              + "' ends or moves '"
              + name
              + "' but may be skipped, so the value might not be ended");
    }
    for (Map.Entry<String, Set<String>> other : uses.entrySet()) {
      String otherUser = other.getKey();
      if (otherUser.equals(consumer) || !other.getValue().contains(name)) {
        continue;
      }
      if (OUTPUT.equals(otherUser) || !reaches(consumer, otherUser)) {
        diagnostics.error(
            move.location(),
            "'"
                + describeUser(otherUser)
                + "' uses '"
                + name
                + "', which '"
                + consumer
                + "' ends or moves: every use must complete before that"
                + (OUTPUT.equals(otherUser) ? "" : " - make '" + consumer + "' depend on it"));
      }
    }
  }

  // ---------------------------------------------------------------------------------------------
  // Helpers

  /** Whether facet {@code from} depends on facet {@code to}, directly or transitively. */
  private boolean reaches(String from, String to) {
    Deque<String> pending = new ArrayDeque<>(List.of(from));
    Set<String> seen = new LinkedHashSet<>();
    while (!pending.isEmpty()) {
      String current = pending.pop();
      for (String next : uses.getOrDefault(current, Set.of())) {
        if (!facets.containsKey(next) || !seen.add(next)) {
          continue;
        }
        if (next.equals(to)) {
          return true;
        }
        pending.push(next);
      }
    }
    return false;
  }

  /** Whether values of {@code type} must be ended explicitly: {@code `explicitEnd(Must)}. */
  private boolean mustEnd(@Nullable TypeRef type) {
    ModelDef model = type == null ? null : table.model(type.name());
    return model != null && model.isExplicitEndMust();
  }

  private boolean isObject(TypeRef type) {
    ModelDef model = table.model(type.name());
    return model != null && model.isObject();
  }

  /**
   * Whether the ownership of {@code name}, of {@code type}, is tracked: it must be ended
   * explicitly, or this vajram ends it explicitly.
   */
  private boolean isTracked(String name, TypeRef type) {
    return mustEnd(type) || (endedExplicitly.contains(name) && isObject(type));
  }

  private boolean isTracked(String name) {
    return owners.contains(name) || borrowed.contains(name);
  }

  private static boolean isFanout(Dependency dependency) {
    return dependency.fanout() || dependency.invocation().fanout();
  }

  private boolean isInput(String name) {
    return vajram.inputs().stream().anyMatch(input -> input.name().equals(name));
  }

  private SourceLocation locationOf(String name) {
    ComputedFacet facet = facets.get(name);
    if (facet instanceof Field field) {
      return field.location();
    }
    if (facet instanceof Dependency dependency) {
      return dependency.location();
    }
    return vajram.location();
  }

  private static String describeUser(String user) {
    return OUTPUT.equals(user) ? "the output block" : user;
  }

  private static String describe(@Nullable Expr value) {
    return value instanceof Expr.VarUse use ? use.name() : "name";
  }
}
