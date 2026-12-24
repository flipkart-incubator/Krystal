package com.flipkart.krystal.keka.rust.resolve;

import com.flipkart.krystal.keka.rust.ast.Accessor;
import com.flipkart.krystal.keka.rust.ast.ComputedFacet;
import com.flipkart.krystal.keka.rust.ast.DepInputResolver;
import com.flipkart.krystal.keka.rust.ast.Dependency;
import com.flipkart.krystal.keka.rust.ast.DependencyInvocation;
import com.flipkart.krystal.keka.rust.ast.Expr;
import com.flipkart.krystal.keka.rust.ast.Field;
import com.flipkart.krystal.keka.rust.ast.InjectionDecl;
import com.flipkart.krystal.keka.rust.ast.InputDecl;
import com.flipkart.krystal.keka.rust.ast.LogicBlock;
import com.flipkart.krystal.keka.rust.ast.ModelDef;
import com.flipkart.krystal.keka.rust.ast.OutputBlock;
import com.flipkart.krystal.keka.rust.ast.Statement;
import com.flipkart.krystal.keka.rust.ast.TypeRef;
import com.flipkart.krystal.keka.rust.ast.VajramDef;
import com.flipkart.krystal.keka.rust.ast.VajramFile;
import com.flipkart.krystal.keka.rust.system.MathFunction;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The static types of a vajram's expressions, as far as Keka knows them: inputs, injections, facets
 * and locals have declared types, literals and operators have fixed rules, and model fields are
 * typed. Anything else (results of native method calls) is unknown ({@code null}); unknown operands
 * are left for the target compiler to check.
 */
public final class ExprTypes {

  private static final Set<String> INTEGERS =
      Set.of("int", "int32", "int64", "int128", "uint32", "uint64", "uint128");
  private static final Set<String> FLOATS = Set.of("float", "float32", "float64", "double");

  private final @Nullable SymbolTable table;
  private final List<VajramFile.ImportDecl> imports;
  private final Map<String, TypeRef> names = new HashMap<>();

  public ExprTypes(@Nullable SymbolTable table, VajramFile file) {
    this(table, file.vajram(), file.imports());
  }

  public ExprTypes(@Nullable SymbolTable table, VajramDef vajram) {
    this(table, vajram, List.of());
  }

  private ExprTypes(
      @Nullable SymbolTable table, VajramDef vajram, List<VajramFile.ImportDecl> imports) {
    this.table = table;
    this.imports = imports;
    for (InputDecl input : vajram.inputs()) {
      names.put(input.name(), input.type());
    }
    for (InjectionDecl injection : vajram.injections()) {
      names.put(injection.name(), injection.type());
    }
    for (ComputedFacet facet : vajram.computedFacets()) {
      if (facet instanceof Field field) {
        names.put(field.name(), field.fanout() ? listOf(field.type()) : field.type());
      } else if (facet instanceof Dependency dependency) {
        boolean fanout = dependency.fanout() || dependency.invocation().fanout();
        names.put(dependency.name(), fanout ? listOf(dependency.type()) : dependency.type());
      }
    }
    if (vajram.outputBlock() instanceof OutputBlock.Logic logic) {
      for (Statement statement : logic.body().statements()) {
        if (statement instanceof Statement.Assign assign) {
          names.put(assign.decl().name(), assign.decl().type());
        }
      }
    }
    registerLambdas(vajram);
    // Outer conditionals are visited before the ones nested in their arms, so a nested subject that
    // reads an outer binding is typed by then.
    ExprWalker.walk(vajram, this::registerConditional);
  }

  // ---------------------------------------------------------------------------------------------
  // Lambdas

  /** The function type each lambda is given to, where one is expected. */
  private final Map<Expr.Lambda, TypeRef> expected = new java.util.IdentityHashMap<>();

  /**
   * Finds the function type expected where each lambda is written (a facet or local declared with
   * one, an input of the vajram it is passed to, or the output of an enclosing lambda), then types
   * each lambda's inputs: the written type, else the expected one. Outer lambdas come first, so a
   * nested lambda's expected type is known by the time it is visited.
   */
  private void registerLambdas(VajramDef vajram) {
    for (ComputedFacet facet : vajram.computedFacets()) {
      if (facet instanceof Field field) {
        if (!field.fanout()) {
          expect(field.value(), field.type());
        }
        scanBlocks(field.value());
      } else if (facet instanceof Dependency dependency) {
        expectInputs(dependency.invocation());
      }
    }
    if (vajram.outputBlock() instanceof OutputBlock.Logic logic) {
      scanBlock(logic.body());
    } else if (vajram.outputBlock() instanceof OutputBlock.Delegate delegate) {
      expectInputs(delegate.invocation());
    }
    // A chain after an accessor (`x.f(...)`) calls methods, not vajrams; the walk reaches the
    // accessor first.
    Set<Expr.FuncChain> methodChains =
        java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    ExprWalker.walk(
        vajram,
        expr -> {
          if (expr instanceof Expr.ChainedCall chained) {
            methodChains.add(chained.call());
          } else if (expr instanceof Expr.FuncChain chain && !methodChains.contains(chain)) {
            expectInputs(chain.calls().get(0));
          } else if (expr instanceof Expr.Lambda lambda) {
            registerLambda(lambda);
          }
        });
  }

  private void expect(Expr value, @Nullable TypeRef type) {
    if (value instanceof Expr.Lambda lambda && type != null) {
      expected.put(lambda, type);
    }
  }

  /** Locals declared with a type, in this block and in every block nested in its expressions. */
  private void scanBlock(LogicBlock block) {
    for (Statement statement : block.statements()) {
      if (statement instanceof Statement.Assign assign) {
        expect(assign.value(), assign.decl().type());
        scanBlocks(assign.value());
      } else if (statement instanceof Statement.Expression expression) {
        scanBlocks(expression.value());
      } else if (statement instanceof Statement.Fail fail) {
        scanBlocks(fail.value());
      }
    }
    if (block.yield() != null) {
      block.yield().values().forEach(this::scanBlocks);
    }
  }

  private void scanBlocks(Expr expr) {
    ExprWalker.walk(
        expr,
        nested -> {
          if (nested instanceof Expr.If conditional) {
            conditional.arms().forEach(arm -> scanLocals(arm.block()));
            if (conditional.elseBlock() != null) {
              scanLocals(conditional.elseBlock());
            }
          } else if (nested instanceof Expr.Lambda lambda) {
            scanLocals(lambda.body());
          }
        });
  }

  /** The typed locals of one block; the walk in {@link #scanBlocks} reaches nested blocks. */
  private void scanLocals(LogicBlock block) {
    for (Statement statement : block.statements()) {
      if (statement instanceof Statement.Assign assign) {
        expect(assign.value(), assign.decl().type());
      }
    }
  }

  /** Lambdas passed by name to a vajram's inputs: {@code apply(f = vj (n) n mul 2)}. */
  private void expectInputs(DependencyInvocation invocation) {
    VajramFile callee = table == null ? null : table.lookup(invocation.vajramName());
    if (callee == null || invocation.fanout()) {
      return;
    }
    for (DepInputResolver resolver : invocation.resolvers()) {
      if (resolver instanceof DepInputResolver.Stat stat && !stat.fanout()) {
        for (int i = 0; i < stat.values().size() && i < stat.targetInputs().size(); i++) {
          expect(stat.values().get(i), inputType(callee, stat.targetInputs().get(i)));
        }
      }
    }
  }

  /** Lambdas passed to a vajram called from a logic block, by name or by position. */
  private void expectInputs(Expr.Call call) {
    VajramFile callee =
        table == null || call.isNew() || call.isSpecial() ? null : table.lookup(call.name());
    if (callee == null) {
      return;
    }
    List<InputDecl> inputs = callee.vajram().inputs();
    for (int i = 0; i < call.args().size(); i++) {
      if (call.named()) {
        expect(call.args().get(i), inputType(callee, call.argNames().get(i)));
      } else if (i < inputs.size()) {
        expect(call.args().get(i), inputs.get(i).type());
      }
    }
  }

  private static @Nullable TypeRef inputType(VajramFile callee, String name) {
    for (InputDecl input : callee.vajram().inputs()) {
      if (input.name().equals(name)) {
        return input.type();
      }
    }
    return null;
  }

  private void registerLambda(Expr.Lambda lambda) {
    TypeRef expectedType = expected.get(lambda);
    TypeRef.VajramType shape = expectedType == null ? null : expectedType.vajramType();
    for (int i = 0; i < lambda.inputs().size(); i++) {
      Expr.Lambda.Input input = lambda.inputs().get(i);
      TypeRef type = input.type();
      if (type == null && shape != null && i < shape.inputs().size()) {
        type = shape.inputs().get(i).type();
      }
      if (type != null) {
        names.put(input.name(), type);
      }
    }
    // The body of `vj (x) vj (y) ...` is given where the outer output type is expected.
    TypeRef output =
        lambda.output() != null ? lambda.output() : shape == null ? null : shape.output();
    if (lambda.body().yield() != null && lambda.body().yield().values().size() == 1) {
      expect(lambda.body().yield().values().get(0), output);
    }
  }

  /** The function type expected where {@code lambda} is written, or null when none is. */
  public @Nullable TypeRef expectedType(Expr.Lambda lambda) {
    return expected.get(lambda);
  }

  /** The type of a lambda's input: written, or taken from the expected type; null if neither. */
  public @Nullable TypeRef inputType(Expr.Lambda.Input input) {
    return names.get(input.name());
  }

  /**
   * The type of a lambda's body value, when Keka knows it. A body that can fail (see {@link
   * #failure}) makes it errable.
   */
  public @Nullable TypeRef bodyType(Expr.Lambda lambda) {
    LogicBlock body = lambda.body();
    if (body.yield() == null || body.yield().values().size() != 1) {
      return body.yield() == null ? TypeRef.simple("void") : null;
    }
    TypeRef value = typeOf(body.yield().values().get(0));
    return value == null || failure(lambda) == null ? value : errable(value);
  }

  /**
   * Why a lambda's body can fail by itself, as the lambda's own local error: an {@code err}
   * statement, or integer {@code +}, {@code sub} or {@code mul}, which can overflow. Null when it
   * cannot. (Errable values in the body, such as a {@code div} by a variable, show in its type.)
   * Lambdas nested in the body are not part of it.
   */
  public @Nullable String failure(Expr.Lambda lambda) {
    if (blockFails(lambda.body())) {
      return "it has an 'err' statement";
    }
    String[] reason = {null};
    ExprWalker.walkLambdaBody(
        lambda,
        expr -> {
          if (reason[0] != null) {
            return;
          }
          if (expr instanceof Expr.If conditional) {
            boolean fails =
                conditional.arms().stream().anyMatch(arm -> blockFails(arm.block()))
                    || (conditional.elseBlock() != null && blockFails(conditional.elseBlock()));
            if (fails) {
              reason[0] = "it has an 'err' statement";
            }
          } else if (expr instanceof Expr.BinaryOp binary
              && (binary.operator().equals("+")
                  || binary.operator().equals("-")
                  || binary.operator().equals("*"))
              && isInteger(operandType(binary))) {
            reason[0] =
                "integer '"
                    + (binary.operator().equals("+")
                        ? "+"
                        : OperatorValidator.keyword(binary.operator()))
                    + "' can overflow";
          }
        });
    return reason[0];
  }

  private static boolean blockFails(LogicBlock block) {
    return block.statements().stream().anyMatch(Statement.Fail.class::isInstance);
  }

  /**
   * Whether {@code value} may be given where {@code target} is expected: its type is unknown, the
   * same, a variant of the target union, a plain value for an errable target, or a numeric literal
   * the target's type adopts.
   */
  public boolean fits(Expr value, TypeRef target) {
    TypeRef type = typeOf(value);
    if (type == null || isAdaptableLiteral(value, plain(target))) {
      return true;
    }
    return fits(type, target);
  }

  public boolean fits(TypeRef type, TypeRef target) {
    if (sameType(type, target)
        || (target.errable() && !type.errable() && sameType(type, plain(target)))) {
      return true;
    }
    return table != null
        && type.errable() == target.errable()
        && table.convertsToUnion(type.name(), target.name());
  }

  /**
   * A conditional's subject is held under its own name while the arms are tried, and an {@code is}
   * arm's binding (unique within the file) has the type of the variant it names.
   */
  private void registerConditional(Expr expr) {
    if (!(expr instanceof Expr.If conditional)) {
      return;
    }
    for (Expr.IfArm arm : conditional.arms()) {
      registerLocals(arm.block());
    }
    if (conditional.elseBlock() != null) {
      registerLocals(conditional.elseBlock());
    }
    if (conditional.subject() == null) {
      return;
    }
    TypeRef subject = typeOf(conditional.subject());
    if (subject == null) {
      return;
    }
    names.put(conditional.subjectName(), subject);
    if (conditional.isHandle()) {
      registerHandleBindings(conditional, subject);
      return;
    }
    ModelDef union = table == null || subject.errable() ? null : table.model(subject.name());
    if (!conditional.isVariantTest() || union == null || !union.isUnion()) {
      return;
    }
    for (Expr.IfArm arm : conditional.arms()) {
      if (arm.isCatchAll()) {
        // A catch-all binds the remaining variants, held as the subject's union.
        if (arm.binding() != null) {
          names.put(arm.binding(), plain(subject));
          bindings.add(arm.binding());
        }
        continue;
      }
      String variant = table.resolveArm(union, arm.variant());
      if (arm.binding() != null && variant != null) {
        names.put(arm.binding(), TypeRef.simple(variant));
        bindings.add(arm.binding());
      }
    }
  }

  /**
   * The bindings of {@code if (x? isa ...)}: a value arm binds the value ({@code T}), an error arm
   * the error model it names, and an error catch-all any error ({@code err}).
   */
  private void registerHandleBindings(Expr.If conditional, TypeRef subject) {
    for (Expr.IfArm arm : conditional.arms()) {
      if (arm.binding() == null) {
        continue;
      }
      TypeRef type =
          switch (arm.kind()) {
            case VALUE -> arm.isCatchAll() ? plain(subject) : TypeRef.simple(arm.variant());
            case ERROR -> TypeRef.simple(arm.isCatchAll() ? ANY_ERROR : arm.variant());
            case NIL -> null;
          };
      if (type != null) {
        names.put(arm.binding(), type);
        bindings.add(arm.binding());
      }
    }
  }

  /** The type of any error: what an error catch-all binds. */
  public static final String ANY_ERROR = "err";

  private final Set<String> bindings = new java.util.HashSet<>();

  /** Locals declared in an arm's block. */
  private void registerLocals(com.flipkart.krystal.keka.rust.ast.LogicBlock block) {
    for (Statement statement : block.statements()) {
      if (statement instanceof Statement.Assign assign) {
        names.put(assign.decl().name(), assign.decl().type());
      }
    }
  }

  /** Whether a name is an {@code is} arm's binding: a borrow of the variant's value. */
  public boolean isBinding(String name) {
    return bindings.contains(name);
  }

  /** The symbol table, when this vajram is typed against one. */
  public @Nullable SymbolTable table() {
    return table;
  }

  public List<VajramFile.ImportDecl> imports() {
    return imports;
  }

  public static boolean isInteger(@Nullable TypeRef type) {
    return type != null && INTEGERS.contains(type.name()) && type.typeArgs().isEmpty();
  }

  public static boolean isFloat(@Nullable TypeRef type) {
    return type != null && FLOATS.contains(type.name()) && type.typeArgs().isEmpty();
  }

  public static boolean isNumeric(@Nullable TypeRef type) {
    return isInteger(type) || isFloat(type);
  }

  public static boolean isNamed(@Nullable TypeRef type, String name) {
    return type != null && type.name().equals(name) && type.typeArgs().isEmpty();
  }

  /**
   * Whether two types are the same, ignoring mutability and completion markers. Two lambda types
   * are the same when their inputs and outputs are, whatever the inputs are named.
   */
  public static boolean sameType(TypeRef first, TypeRef second) {
    if ((first.vajramType() == null) != (second.vajramType() == null)) {
      return false;
    }
    if (first.vajramType() != null) {
      var a = first.vajramType();
      var b = second.vajramType();
      if (a.inputs().size() != b.inputs().size() || !sameType(a.output(), b.output())) {
        return false;
      }
      for (int i = 0; i < a.inputs().size(); i++) {
        if (!sameType(a.inputs().get(i).type(), b.inputs().get(i).type())) {
          return false;
        }
      }
      return true;
    }
    if (!first.name().equals(second.name())
        || first.errable() != second.errable()
        || first.typeArgs().size() != second.typeArgs().size()) {
      return false;
    }
    for (int i = 0; i < first.typeArgs().size(); i++) {
      if (!sameType(first.typeArgs().get(i), second.typeArgs().get(i))) {
        return false;
      }
    }
    return true;
  }

  public static TypeRef plain(TypeRef type) {
    return new TypeRef(
        type.name(),
        type.typeArgs(),
        type.grouperType(),
        false,
        false,
        false,
        false,
        null,
        type.vajramType());
  }

  private static TypeRef errable(TypeRef type) {
    return new TypeRef(
        type.name(),
        type.typeArgs(),
        type.grouperType(),
        true,
        false,
        false,
        false,
        null,
        type.vajramType());
  }

  private static TypeRef listOf(TypeRef element) {
    return new TypeRef("List", List.of(plain(element)), false, false, false, false);
  }

  /** The type of an expression, or null when Keka does not know it. */
  public @Nullable TypeRef typeOf(Expr expr) {
    if (expr instanceof Expr.VarUse use) {
      if (use.name().equals("nil")) {
        return null;
      }
      TypeRef type = names.get(use.name());
      return type == null ? null : use.errableSuffix() ? errable(type) : withoutCompletion(type);
    }
    if (expr instanceof Expr.StringLiteral) {
      return TypeRef.simple("string");
    }
    if (expr instanceof Expr.IntLiteral) {
      return TypeRef.simple("int64");
    }
    if (expr instanceof Expr.FloatLiteral) {
      return TypeRef.simple("float64");
    }
    if (expr instanceof Expr.BoolLiteral || expr instanceof Expr.Not) {
      return TypeRef.simple("bool");
    }
    if (expr instanceof Expr.Neg neg) {
      TypeRef operand = typeOf(neg.operand());
      return isNumeric(operand) ? operand : null;
    }
    if (expr instanceof Expr.BinaryOp binary) {
      return typeOfBinary(binary);
    }
    if (expr instanceof Expr.NewModel newModel) {
      return TypeRef.simple(newModel.name());
    }
    if (expr instanceof Expr.If conditional) {
      return typeOfIf(conditional);
    }
    if (expr instanceof Expr.IsTest) {
      return TypeRef.simple("bool");
    }
    if (expr instanceof Expr.Lambda lambda) {
      return typeOfLambda(lambda);
    }
    if (expr instanceof Expr.FuncChain chain && chain.calls().size() == 1) {
      return typeOfBareCall(chain.calls().get(0));
    }
    if (expr instanceof Expr.MemberAccess access && access.accessor() == Accessor.DOT) {
      TypeRef target = typeOf(access.target());
      ModelDef model = target == null || table == null ? null : table.model(target.name());
      if (model != null && !target.errable()) {
        for (ModelDef.FieldDecl field : model.fields()) {
          if (field.name().equals(access.member())) {
            return field.type();
          }
        }
      }
    }
    return null;
  }

  /**
   * A lambda's type: its inputs' types (written or expected), and its output (written, expected or
   * inferred from its body). Null when any of them is unknown.
   */
  private @Nullable TypeRef typeOfLambda(Expr.Lambda lambda) {
    List<TypeRef.VajramType.Input> inputs = new java.util.ArrayList<>();
    for (Expr.Lambda.Input input : lambda.inputs()) {
      TypeRef type = inputType(input);
      if (type == null) {
        return null;
      }
      inputs.add(new TypeRef.VajramType.Input(input.writtenName(), type));
    }
    TypeRef expectedType = expected.get(lambda);
    TypeRef output =
        lambda.output() != null
            ? lambda.output()
            : expectedType != null && expectedType.vajramType() != null
                ? expectedType.vajramType().output()
                : bodyType(lambda);
    return output == null ? null : TypeRef.ofVajram(inputs, output, lambda.mutating());
  }

  /** The type every block gives, when Keka knows them all and they agree; otherwise null. */
  public @Nullable TypeRef typeOfIf(Expr.If conditional) {
    TypeRef common = null;
    for (Expr value : armValues(conditional)) {
      TypeRef type = value == null ? TypeRef.simple("void") : typeOf(value);
      if (type == null || (common != null && !sameType(common, type))) {
        return null;
      }
      common = type;
    }
    return common;
  }

  /** The comparison an arm of a comparing conditional makes: {@code subject op rhs}. */
  public static Expr.BinaryOp comparison(Expr.If conditional, Expr.IfArm arm) {
    return new Expr.BinaryOp(
        new Expr.VarUse(conditional.subjectName(), false),
        conditional.operator(),
        java.util.Objects.requireNonNull(arm.test()));
  }

  /**
   * The value every block yields, including the else block's: null for a block that yields nothing.
   */
  public static List<@Nullable Expr> armValues(Expr.If conditional) {
    List<com.flipkart.krystal.keka.rust.ast.LogicBlock> blocks = new java.util.ArrayList<>();
    conditional.arms().forEach(arm -> blocks.add(arm.block()));
    if (conditional.elseBlock() != null) {
      blocks.add(conditional.elseBlock());
    }
    List<@Nullable Expr> values = new java.util.ArrayList<>();
    for (var block : blocks) {
      if (!fails(block)) {
        values.add(yieldOf(block));
      }
    }
    return values;
  }

  /** A block that ends in an {@code err} statement gives no value, so it agrees with any type. */
  private static boolean fails(com.flipkart.krystal.keka.rust.ast.LogicBlock block) {
    return block.yield() == null
        && !block.statements().isEmpty()
        && block.statements().get(block.statements().size() - 1) instanceof Statement.Fail;
  }

  /** The single value a block yields, or null. */
  public static @Nullable Expr yieldOf(com.flipkart.krystal.keka.rust.ast.LogicBlock block) {
    return block.yield() != null && block.yield().values().size() == 1
        ? block.yield().values().get(0)
        : null;
  }

  /**
   * A bare call is a call to a vajram: its declared output, errable ({@code T?}) when the callee
   * is. {@code max} and {@code min} return their operands' type; {@code round} returns an {@code
   * int64}.
   */
  public @Nullable TypeRef typeOfBareCall(Expr.Call call) {
    if (call.isNew() || call.isSpecial()) {
      return null;
    }
    var math = MathFunction.lookup(call.name(), imports);
    if (math.isPresent()) {
      if (math.get() == MathFunction.ROUND) {
        return TypeRef.simple("int64");
      }
      if (call.args().size() != 2) {
        return null;
      }
      return operandType(new Expr.BinaryOp(call.args().get(0), "max", call.args().get(1)));
    }
    VajramFile callee = table == null ? null : table.lookup(call.name());
    if (callee == null) {
      return null;
    }
    TypeRef output = withoutCompletion(callee.vajram().outputType());
    return table.isErrable(callee) ? errable(output) : output;
  }

  private static TypeRef withoutCompletion(TypeRef type) {
    if (type.vajramType() != null) {
      return type; // a lambda type has no completion, and its `*` is part of the type
    }
    return new TypeRef(
        type.name(), type.typeArgs(), type.grouperType(), type.errable(), false, false);
  }

  private @Nullable TypeRef typeOfBinary(Expr.BinaryOp binary) {
    return switch (binary.operator()) {
      case "<", "<=", ">", ">=", "==", "same", "&&", "||" -> TypeRef.simple("bool");
      default -> {
        TypeRef operand = operandType(binary);
        if (operand == null) {
          yield null;
        }
        boolean division = binary.operator().equals("/") || binary.operator().equals("%");
        yield division && isInteger(operand) && !isNonZeroConstant(binary.right())
            ? errable(operand)
            : operand;
      }
    };
  }

  /**
   * The type both operands share, once a numeric literal takes the type of the other operand: in
   * {@code count + 1}, {@code 1} is whatever {@code count} is. Null when neither side is known.
   */
  public @Nullable TypeRef operandType(Expr.BinaryOp binary) {
    TypeRef left = typeOf(binary.left());
    TypeRef right = typeOf(binary.right());
    if (isAdaptableLiteral(binary.left(), right)) {
      return right;
    }
    if (isAdaptableLiteral(binary.right(), left)) {
      return left;
    }
    return left != null ? left : right;
  }

  /** The types of the two operands after literal adoption: {@code [left, right]}. */
  public @Nullable TypeRef[] operandTypes(Expr.BinaryOp binary) {
    TypeRef left = typeOf(binary.left());
    TypeRef right = typeOf(binary.right());
    if (isAdaptableLiteral(binary.left(), right)) {
      left = right;
    } else if (isAdaptableLiteral(binary.right(), left)) {
      right = left;
    }
    return new TypeRef[] {left, right};
  }

  /** An integer literal takes any numeric type; a float literal only a float type. */
  private static boolean isAdaptableLiteral(Expr literal, @Nullable TypeRef other) {
    if (other == null || other.errable()) {
      return false;
    }
    return (literal instanceof Expr.IntLiteral && isNumeric(other))
        || (literal instanceof Expr.FloatLiteral && isFloat(other));
  }

  public static boolean isNonZeroConstant(Expr expr) {
    return expr instanceof Expr.IntLiteral literal
        && !literal.text().replace("-", "").matches("0+");
  }
}
