package com.flipkart.krystal.keka.rust.codegen;

import com.flipkart.krystal.keka.rust.ast.Accessor;
import com.flipkart.krystal.keka.rust.ast.Expr;
import com.flipkart.krystal.keka.rust.ast.InputDecl;
import com.flipkart.krystal.keka.rust.ast.LogicBlock;
import com.flipkart.krystal.keka.rust.ast.ModelDef;
import com.flipkart.krystal.keka.rust.ast.Statement;
import com.flipkart.krystal.keka.rust.ast.TypeRef;
import com.flipkart.krystal.keka.rust.ast.VajramFile;
import com.flipkart.krystal.keka.rust.ast.YieldStatement;
import com.flipkart.krystal.keka.rust.resolve.ExprTypes;
import com.flipkart.krystal.keka.rust.resolve.SymbolTable;
import com.flipkart.krystal.keka.rust.system.MathFunction;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Renders keka expressions as Rust source text, scoped to one Vajram's input/injection names (so a
 * bare reference to a facet or injected dependency resolves to {@code inputs.x} / {@code deps.x}
 * rather than a dangling free identifier).
 *
 * <p>Per the confirmed compiler strategy this is <b>structural transliteration, not semantic
 * transpilation</b>: Rust already supports the same fluent {@code a.b().c()} method-call syntax as
 * Java, so call chains carry over almost verbatim as plain Rust method calls - the compiler does
 * not try to know what any given method call "means". The only things actually desugared here are
 * keka's own operators:
 *
 * <ul>
 *   <li>{@code ~} (soon) in an accessor -&gt; {@code .await} inserted before the following call
 *   <li>{@code ?} (errable) in an accessor -&gt; no extra syntax; the method that follows (e.g.
 *       {@code default}, {@code valuePresent}) is just a trait method call on the {@code Result<T,
 *       VajramError>} that the errable facet already compiled to - see the {@code keka_rt::Errable}
 *       trait in the bundled prelude.
 *   <li>{@code new Foo(args)} -&gt; {@code Foo::new(args)}
 *   <li>{@code #name(args)} -&gt; a call to a generated {@code <name>_key(args)} helper
 * </ul>
 *
 * Anything this doesn't know how to map (e.g. Java stdlib idioms with no Rust equivalent) is still
 * emitted verbatim; it is expected to surface as a real {@code rustc} error rather than a silent
 * miscompile, which is intentional - see the plan's non-goals.
 */
public final class ExprEmitter {

  private final Set<String> inputNames;
  private final Set<String> injectionNames;
  private final Map<String, String> boundaryTypeNames;
  private final Set<String> localFacetNames;
  private final Set<String> stringFacetNames;
  private final @Nullable SymbolTable symbolTable;
  private final Set<String> arenaFacetNames;

  public ExprEmitter(
      Set<String> inputNames,
      Set<String> injectionNames,
      Map<String, String> boundaryTypeNames,
      Set<String> localFacetNames,
      Set<String> stringFacetNames) {
    this(
        inputNames,
        injectionNames,
        boundaryTypeNames,
        localFacetNames,
        stringFacetNames,
        null,
        Set.of());
  }

  /**
   * {@code symbolTable} lets {@code new Model(...)} find the model's fields and defaults; {@code
   * arenaFacetNames} are the non-{@code `local} facets, held as {@code &'a T}.
   */
  public ExprEmitter(
      Set<String> inputNames,
      Set<String> injectionNames,
      Map<String, String> boundaryTypeNames,
      Set<String> localFacetNames,
      Set<String> stringFacetNames,
      @Nullable SymbolTable symbolTable,
      Set<String> arenaFacetNames) {
    this.inputNames = inputNames;
    this.injectionNames = injectionNames;
    this.boundaryTypeNames = boundaryTypeNames;
    this.localFacetNames = localFacetNames;
    this.stringFacetNames = stringFacetNames;
    this.symbolTable = symbolTable;
    this.arenaFacetNames = arenaFacetNames;
  }

  /** Inputs and facets whose declared type is an object model ({@code `obj}). */
  private Set<String> objectNames = Set.of();

  /** Static types of the current vajram's expressions, where Keka knows them. */
  private @Nullable ExprTypes types;

  public ExprEmitter withTypes(ExprTypes types) {
    this.types = types;
    return this;
  }

  /** The vajram's declared output type: what the output block's value is converted to. */
  private @Nullable TypeRef outputType;

  public ExprEmitter withOutputType(TypeRef outputType) {
    this.outputType =
        new TypeRef(
            outputType.name(),
            outputType.typeArgs(),
            outputType.grouperType(),
            false,
            false,
            false);
    return this;
  }

  /**
   * An operator whose operands Keka knows to be built-in numbers, bools or strings. Operands are
   * read through {@code v::<T, _>} so that values and references mix freely. Integer {@code +},
   * {@code sub} and {@code mul} fail the element on overflow ({@code break '__item}); integer
   * {@code div} and {@code rem} are errable unless the divisor is a non-zero constant. Returns null
   * for anything else, which keeps the plain transliteration.
   */
  private @Nullable String emitTypedBinary(Expr.BinaryOp b) {
    if (types == null) {
      return null;
    }
    String op = b.operator();
    TypeRef[] operands = types.operandTypes(b);
    if (op.equals("same")) {
      return emitSame(b, operands[0], operands[1]);
    }
    if (op.equals("==") && operands[0] != null && operands[1] != null) {
      String union = emitUnionEquality(b, operands[0], operands[1]);
      if (union != null) {
        return union;
      }
    }
    if (operands[0] == null
        || operands[1] == null
        || !ExprTypes.sameType(operands[0], operands[1])) {
      return null; // not fully known to Keka: keep the plain transliteration
    }
    TypeRef type = operands[0];
    if (type.errable()) {
      return null;
    }
    if (op.equals("==") && symbolTable != null && symbolTable.model(type.name()) != null) {
      return null; // a model: compared below
    }
    boolean comparison =
        op.equals("<") || op.equals("<=") || op.equals(">") || op.equals(">=") || op.equals("==");
    if (ExprTypes.isNamed(type, "string")) {
      return comparison
          ? emit(b.left()) + ".as_str() " + op + " " + emit(b.right()) + ".as_str()"
          : null; // `+` on strings keeps its own lowering
    }
    if (!ExprTypes.isNumeric(type) && !ExprTypes.isNamed(type, "bool")) {
      return null;
    }
    String rust = TypeMapper.toRustValueType(ExprTypes.plain(type));
    String left = "crate::keka_rt::v::<" + rust + ", _>(" + emit(b.left()) + ")";
    String right = "crate::keka_rt::v::<" + rust + ", _>(" + emit(b.right()) + ")";
    if (ExprTypes.isInteger(type)) {
      switch (op) {
        case "+", "-", "*" -> {
          String fn = op.equals("+") ? "add" : op.equals("-") ? "sub" : "mul";
          return "match crate::keka_rt::"
              + fn
              + "("
              + left
              + ", "
              + right
              + ") { Ok(__v) => __v, Err(__e) => break '__item Err(__e) }";
        }
        case "/", "%" -> {
          if (!ExprTypes.isNonZeroConstant(b.right())) {
            return "crate::keka_rt::"
                + (op.equals("/") ? "div" : "rem")
                + "("
                + left
                + ", "
                + right
                + ")";
          }
        }
        default -> {}
      }
    }
    return left + " " + op + " " + right;
  }

  /**
   * {@code a same b}: physical sameness (see the {@code Same} trait in the prelude). Strings, bools
   * and integers compare by value, floats bitwise, and models through their generated {@code Same}
   * impl (contents for a value, identity for an object). A variant compared with its union is
   * converted to the union first.
   */
  private String emitSame(Expr.BinaryOp b, @Nullable TypeRef left, @Nullable TypeRef right) {
    if (left != null
        && right != null
        && symbolTable != null
        && !left.errable()
        && !right.errable()) {
      boolean leftWidens = symbolTable.convertsToUnion(left.name(), right.name());
      boolean rightWidens = symbolTable.convertsToUnion(right.name(), left.name());
      if (leftWidens || rightWidens) {
        TypeRef union = leftWidens ? right : left;
        String rust = TypeMapper.toRustValueType(plainType(union));
        String wide = leftWidens ? emit(b.right()) : emit(b.left());
        Expr narrow = leftWidens ? b.left() : b.right();
        return "crate::keka_rt::Same::same(std::borrow::Borrow::<"
            + rust
            + ">::borrow(&("
            + wide
            + ")), &"
            + emitAs(narrow, union)
            + ")";
      }
    }
    if (left == null || right == null || !ExprTypes.sameType(left, right)) {
      return "crate::keka_rt::Same::same(&(" + emit(b.left()) + "), &(" + emit(b.right()) + "))";
    }
    String rust = TypeMapper.toRustValueType(left.errable() ? left : ExprTypes.plain(left));
    if (!left.errable() && (ExprTypes.isNumeric(left) || ExprTypes.isNamed(left, "bool"))) {
      String l = "crate::keka_rt::v::<" + rust + ", _>(" + emit(b.left()) + ")";
      String r = "crate::keka_rt::v::<" + rust + ", _>(" + emit(b.right()) + ")";
      return ExprTypes.isInteger(left) || ExprTypes.isNamed(left, "bool")
          ? l + " == " + r
          : l + ".to_bits() == " + r + ".to_bits()";
    }
    if (!left.errable() && ExprTypes.isNamed(left, "string")) {
      return emit(b.left()) + ".as_str() == " + emit(b.right()) + ".as_str()";
    }
    return "crate::keka_rt::Same::same(std::borrow::Borrow::<"
        + rust
        + ">::borrow(&("
        + emit(b.left())
        + ")), std::borrow::Borrow::<"
        + rust
        + ">::borrow(&("
        + emit(b.right())
        + ")))";
  }

  /**
   * A variant compared with its union: the variant side is converted to the union, and both sides
   * are compared as {@code &Union} (each side may be a value or a reference).
   */
  private @Nullable String emitUnionEquality(Expr.BinaryOp b, TypeRef left, TypeRef right) {
    if (symbolTable == null || left.errable() || right.errable()) {
      return null;
    }
    boolean leftWidens = symbolTable.convertsToUnion(left.name(), right.name());
    boolean rightWidens = symbolTable.convertsToUnion(right.name(), left.name());
    if (!leftWidens && !rightWidens) {
      return null;
    }
    TypeRef union = leftWidens ? right : left;
    String rust = TypeMapper.toRustValueType(plainType(union));
    String wide = leftWidens ? emit(b.right()) : emit(b.left());
    Expr narrow = leftWidens ? b.left() : b.right();
    return "std::borrow::Borrow::<"
        + rust
        + ">::borrow(&("
        + wide
        + ")) == &"
        + emitAs(narrow, union);
  }

  public ExprEmitter withObjectNames(Set<String> objectNames) {
    this.objectNames = objectNames;
    return this;
  }

  private boolean isObject(Expr expr) {
    return expr instanceof Expr.VarUse use
        && !use.errableSuffix()
        && objectNames.contains(use.name());
  }

  /**
   * A reference to the value: a `local` facet is an owned Rust value, everything else a {@code &T}.
   */
  private String emitReference(Expr expr) {
    String emitted = emit(expr);
    return expr instanceof Expr.VarUse use && localFacetNames.contains(use.name())
        ? "&" + emitted
        : emitted;
  }

  /**
   * Whether a bare name is a {@code `local} facet: a plain owned Rust value freed when this
   * Vajram's {@code call} returns, rather than a {@code &'a T} borrowed out of the output arena.
   * Callers that hand this facet's value across a boundary (into a dependency's inputs, or into
   * this Vajram's own output) must re-home it into the target arena rather than pass it through
   * bare.
   */
  public boolean isLocalFacetName(String name) {
    return localFacetNames.contains(name);
  }

  public String emit(Expr expr) {
    // Note: not a `switch` over the sealed Expr hierarchy - pattern-matching switch is a preview
    // feature on the project's Java 17 toolchain, so we use plain instanceof (stable since 16).
    if (expr instanceof Expr.VarUse v) {
      return emitVarUse(v);
    } else if (expr instanceof Expr.StringLiteral s) {
      return s.javaText() + ".to_string()";
    } else if (expr instanceof Expr.IntLiteral i) {
      return i.text();
    } else if (expr instanceof Expr.FloatLiteral f) {
      return f.text();
    } else if (expr instanceof Expr.BoolLiteral b) {
      return Boolean.toString(b.value());
    } else if (expr instanceof Expr.Array a) {
      return "vec!["
          + a.elements().stream()
              .map(this::emitArrayElement)
              .reduce((x, y) -> x + ", " + y)
              .orElse("")
          + "]";
    } else if (expr instanceof Expr.Not n) {
      return "!(" + emit(n.operand()) + ")";
    } else if (expr instanceof Expr.Neg n) {
      return "(-(" + emit(n.operand()) + "))";
    } else if (expr instanceof Expr.Lambda lambda) {
      return emitLambda(lambda);
    } else if (expr instanceof Expr.BinaryOp b) {
      String typed = emitTypedBinary(b);
      if (typed != null) {
        return "(" + typed + ")";
      }
      if ("+".equals(b.operator())) {
        return "("
            + emitAdditionOperand(b.left(), true, false)
            + " + "
            + emitAdditionOperand(b.right(), false, isStringExpression(b.left()))
            + ")";
      }
      if ("==".equals(b.operator()) && isObject(b.left()) && isObject(b.right())) {
        // An object is equal only to itself: compare identities, not contents.
        return "std::ptr::eq(" + emitReference(b.left()) + ", " + emitReference(b.right()) + ")";
      }
      // Parenthesized so that the tree's grouping survives Rust's own precedence.
      return "(" + emit(b.left()) + " " + b.operator() + " " + emit(b.right()) + ")";
    } else if (expr instanceof Expr.MethodRef m) {
      return emit(m.target()) + "::" + m.member();
    } else if (expr instanceof Expr.MemberAccess m) {
      return emit(m.target()) + connector(m.accessor()) + m.member();
    } else if (expr instanceof Expr.ChainedCall c) {
      if (isStringPrefix(c)) {
        Expr.Call first = c.call().calls().get(0);
        return emit(c.target())
            + ".chars().take(("
            + "*"
            + emit(first.args().get(0))
            + ") as usize).collect::<String>()";
      }
      return emit(c.target()) + connector(c.accessor()) + emitChain(c.call(), false);
    } else if (expr instanceof Expr.GrouperRef g) {
      return g.name() + "_key";
    } else if (expr instanceof Expr.Call c) {
      return emitCall(c);
    } else if (expr instanceof Expr.FuncChain fc) {
      return emitChain(fc, true);
    } else if (expr instanceof Expr.NewModel n) {
      return emitNewModel(n.name(), n.arguments());
    } else if (expr instanceof Expr.If conditional) {
      return emitIf(conditional, null);
    } else if (expr instanceof Expr.IsTest test) {
      return emitIsTest(test);
    }
    throw new IllegalStateException("Unhandled expr kind: " + expr.getClass());
  }

  /**
   * A struct literal: given fields use their values, omitted fields take their constant default,
   * and an omitted errable field is {@code nil}.
   */
  private String emitNewModel(String name, List<Expr.NewModel.Argument> arguments) {
    ModelDef model = Objects.requireNonNull(symbolTable).model(name);
    Map<String, Expr> given = new HashMap<>();
    arguments.forEach(argument -> given.put(argument.name(), argument.value()));
    StringBuilder sb = new StringBuilder(Naming.rustModelName(name)).append(" { ");
    for (ModelDef.FieldDecl field : Objects.requireNonNull(model).fields()) {
      Expr value = given.get(field.name());
      String rust;
      if (value != null && convertsTo(value, field.type())) {
        rust = emitAs(value, field.type());
      } else if (value != null && value instanceof Expr.If conditional) {
        rust = emitIf(conditional, field.type());
      } else if (value != null) {
        rust = emitModelFieldValue(value, field.type());
      } else if (field.defaultValue() != null) {
        TypeRef plain =
            new TypeRef(field.type().name(), field.type().typeArgs(), false, false, false, false);
        String constant = ModelEmitter.emitConstant(field.defaultValue(), plain);
        rust = field.type().errable() ? "Ok(" + constant + ")" : constant;
      } else {
        rust = "crate::keka_rt::nil()";
      }
      sb.append(field.name()).append(": ").append(rust).append(", ");
    }
    return sb.append("}").toString();
  }

  private String emitModelFieldValue(Expr value, TypeRef fieldType) {
    if (fieldType.errable()) {
      if (value instanceof Expr.VarUse v && "nil".equals(v.name())) {
        return emit(v);
      }
      if (value instanceof Expr.VarUse v && v.errableSuffix()) {
        return emit(v) + ".clone()";
      }
      return "Ok(" + emitModelFieldValue(value, plainType(fieldType)) + ")";
    }
    if (value instanceof Expr.VarUse v) {
      String name = emit(v);
      if (localFacetNames.contains(v.name())) {
        return name + ".clone()";
      }
      if (types != null && types.isBinding(v.name())) {
        return "(*" + name + ").clone()"; // a binding borrows the variant's value
      }
      if (inputNames.contains(v.name())
          || injectionNames.contains(v.name())
          || arenaFacetNames.contains(v.name())) {
        return "(*" + name + ").clone()";
      }
    }
    if (value instanceof Expr.MemberAccess access && access.accessor() == Accessor.DOT) {
      // A field read through a borrowed value: the new model needs its own copy of the field.
      return "(" + emit(value) + ").clone()";
    }
    return emit(value);
  }

  /**
   * {@code value} where a value of type {@code expected} is wanted. A conditional gives that type
   * from every arm; a variant, or a smaller union, is converted to the expected union. Anything
   * else is emitted as usual.
   */
  public String emitAs(Expr value, @Nullable TypeRef expected) {
    if (value instanceof Expr.If conditional) {
      return emitIf(conditional, expected);
    }
    if (expected != null && convertsTo(value, expected)) {
      return TypeMapper.toRustValueType(plainType(expected))
          + "::from("
          + emitModelFieldValue(value, plainType(Objects.requireNonNull(types).typeOf(value)))
          + ")";
    }
    return emit(value);
  }

  /** Whether a value must be converted to be used as {@code expected}: a variant to its union. */
  private boolean convertsTo(Expr value, TypeRef expected) {
    if (types == null || symbolTable == null || expected.errable()) {
      return false;
    }
    TypeRef type = types.typeOf(value);
    return type != null
        && !type.errable()
        && symbolTable.convertsToUnion(type.name(), expected.name());
  }

  /**
   * An arm's value, owned, as {@code expected} when that is known: arms are alternatives, so they
   * must all be the same Rust type, whether they create a value or read one.
   */
  private String emitArm(Expr value, @Nullable TypeRef expected) {
    if (expected != null && (convertsTo(value, expected) || value instanceof Expr.If)) {
      return emitAs(value, expected);
    }
    if (value instanceof Expr.If conditional) {
      return emitIf(conditional, null);
    }
    TypeRef type = expected != null ? expected : types == null ? null : types.typeOf(value);
    return type == null ? emit(value) : emitModelFieldValue(value, plainType(type));
  }

  /**
   * An arm's block: its statements, then its value, owned and as {@code expected} when that is
   * known. An {@code err} statement fails just this element ({@code break '__item}).
   */
  private String emitArmBlock(LogicBlock block, @Nullable TypeRef expected) {
    StringBuilder sb = new StringBuilder("{ ");
    for (Statement statement : block.statements()) {
      if (statement instanceof Statement.Fail thrown) {
        sb.append("break '__item Err(").append(emitFailure(thrown.value())).append("); ");
      } else {
        sb.append(emitStatement(statement)).append(' ');
      }
    }
    Expr value = ExprTypes.yieldOf(block);
    if (value != null) {
      sb.append(emitArm(value, expected));
    } else if (block.yield() != null) {
      sb.append(emitYieldValue(block.yield()));
    }
    return sb.append(" }").toString();
  }

  /**
   * A plain condition becomes a Rust {@code if}/{@code else}. An exhaustive or {@code else}-ended
   * {@code is} test becomes a {@code match} on a borrow of the subject (see {@link
   * #emitVariantTest}). Comparisons and {@code not is} become an {@code if}/{@code else if} chain
   * over the subject, which is evaluated once. Only the chosen block runs.
   */
  /**
   * The {@code VajramError} an {@code err} statement fails with. A new error model's value is
   * wrapped; a bound error ({@code err e;}, a borrow) is cloned first.
   */
  private String emitFailure(Expr value) {
    if (value instanceof Expr.VarUse) {
      return "VajramError::from((*" + emit(value) + ").clone())";
    }
    return "VajramError::from(" + emit(value) + ")";
  }

  /**
   * {@code if (x? isa ...)} becomes a {@code match} on a borrow of the {@code Result}: {@code Ok}
   * for the value arm, then {@code nil}, then each error arm in order, guarded by a downcast to the
   * error model it names (any of a union's variants, rebuilt as the union to bind it). An error
   * catch-all binds the {@code &VajramError}. Without {@code else}, the arms cover the value, the
   * domain and nil; what is left is a nonlocal error no arm names.
   */
  private String emitHandle(
      Expr.If conditional, @Nullable TypeRef expected, @Nullable String elseBlock) {
    SymbolTable table = Objects.requireNonNull(symbolTable);
    StringBuilder sb =
        new StringBuilder("match &(")
            .append(emit(Objects.requireNonNull(conditional.subject())))
            .append(") { ");
    for (Expr.IfArm arm : conditional.arms()) {
      if (arm.kind() == Expr.ArmKind.VALUE) {
        sb.append("Ok(")
            .append(arm.binding() == null ? "_" : arm.binding())
            .append(") => ")
            .append(emitArmBlock(arm.block(), expected))
            .append(", ");
        break; // a later value arm can never match
      }
    }
    for (Expr.IfArm arm : conditional.arms()) {
      if (arm.kind() == Expr.ArmKind.NIL) {
        sb.append("Err(__e) if __e.is_nil() => ")
            .append(emitArmBlock(arm.block(), expected))
            .append(", ");
      }
    }
    for (Expr.IfArm arm : conditional.arms()) {
      if (arm.kind() != Expr.ArmKind.ERROR) {
        continue;
      }
      String block = emitArmBlock(arm.block(), expected);
      if (arm.isCatchAll()) {
        String name = arm.binding() == null ? "__e" : arm.binding();
        sb.append("Err(")
            .append(name)
            .append(") if !")
            .append(name)
            .append(".is_nil() => ")
            .append(block)
            .append(", ");
        continue;
      }
      ModelDef model = Objects.requireNonNull(table.model(Objects.requireNonNull(arm.variant())));
      List<String> variants = model.isUnion() ? table.variantsOf(model) : List.of(model.name());
      String guard =
          variants.stream()
              .map(
                  variant ->
                      "__e.downcast_ref::<" + Naming.rustModelName(variant) + ">().is_some()")
              .collect(java.util.stream.Collectors.joining(" || "));
      sb.append("Err(__e) if ").append(guard).append(" => ");
      if (arm.binding() == null) {
        sb.append(block).append(", ");
        continue;
      }
      String bound;
      if (!model.isUnion()) {
        bound = "__e.downcast_ref::<" + Naming.rustModelName(model.name()) + ">().unwrap()";
      } else {
        String union = Naming.rustModelName(model.name());
        StringBuilder rebuild = new StringBuilder("&(");
        for (String variant : variants) {
          String rust = Naming.rustModelName(variant);
          rebuild
              .append("if let Some(__v) = __e.downcast_ref::<")
              .append(rust)
              .append(">() { ")
              .append(union)
              .append("::from(__v.clone()) } else ");
        }
        bound = rebuild.append("{ unreachable!() })").toString();
      }
      sb.append("{ let ")
          .append(arm.binding())
          .append(" = ")
          .append(bound)
          .append("; ")
          .append(block)
          .append(" }, ");
    }
    if (elseBlock != null) {
      sb.append("_ => ").append(elseBlock).append(", ");
    } else {
      sb.append("Err(__e) => panic!(\"nonlocal error not handled: {}\", __e), ");
    }
    return sb.append("}").toString();
  }

  private String emitIf(Expr.If conditional, @Nullable TypeRef expected) {
    String elseBlock =
        conditional.elseBlock() == null ? null : emitArmBlock(conditional.elseBlock(), expected);
    if (conditional.isHandle()) {
      return emitHandle(conditional, expected, elseBlock);
    }
    if (conditional.isCondition()) {
      Expr.IfArm arm = conditional.arms().get(0);
      // Read through `v`, so that a bool facet (a `&bool`) and a computed bool both work.
      return "if crate::keka_rt::v::<bool, _>("
          + emit(Objects.requireNonNull(arm.test()))
          + ") "
          + emitArmBlock(arm.block(), expected)
          + " else "
          + Objects.requireNonNull(elseBlock);
    }
    if (conditional.isVariantTest() && !conditional.negated()) {
      return emitVariantTest(conditional, expected, elseBlock);
    }
    String subject = conditional.subjectName();
    StringBuilder sb =
        new StringBuilder("{ let ")
            .append(subject)
            .append(" = ")
            .append(conditional.isVariantTest() ? "&(" : "")
            .append(emit(Objects.requireNonNull(conditional.subject())))
            .append(conditional.isVariantTest() ? ")" : "")
            .append("; ");
    String keyword = "if ";
    for (Expr.IfArm arm : conditional.arms()) {
      String test =
          conditional.isVariantTest()
              ? "matches!(" + subject + ", " + variantPattern(conditional, arm.variant()) + ")"
              : emit(ExprTypes.comparison(conditional, arm));
      sb.append(keyword)
          .append(conditional.negated() ? "!" + test : test)
          .append(" ")
          .append(emitArmBlock(arm.block(), expected))
          .append(" ");
      keyword = "else if ";
    }
    return sb.append("else ").append(Objects.requireNonNull(elseBlock)).append(" }").toString();
  }

  /** The union the subject of an {@code isa} test belongs to. */
  private ModelDef unionOf(Expr subject) {
    TypeRef type = Objects.requireNonNull(Objects.requireNonNull(types).typeOf(subject));
    return Objects.requireNonNull(Objects.requireNonNull(symbolTable).model(type.name()));
  }

  /** The Rust pattern matching a variant (or each variant of a union listed inside). */
  private String variantPattern(ModelDef union, String written) {
    SymbolTable table = Objects.requireNonNull(symbolTable);
    String variant = Objects.requireNonNull(table.resolveArm(union, written));
    String unionRust = Naming.rustModelName(union.name());
    return table.variantsMatched(variant).stream()
        .map(member -> unionRust + "::" + Naming.rustModelName(member) + "(_)")
        .collect(java.util.stream.Collectors.joining(" | "));
  }

  private String variantPattern(Expr.If conditional, @Nullable String written) {
    return variantPattern(
        unionOf(Objects.requireNonNull(conditional.subject())), Objects.requireNonNull(written));
  }

  /** {@code subject isa Variant} as a bool. */
  private String emitIsTest(Expr.IsTest test) {
    String matches =
        "matches!(&("
            + emit(test.subject())
            + "), "
            + variantPattern(unionOf(test.subject()), test.variant())
            + ")";
    return test.negated() ? "!" + matches : matches;
  }

  /**
   * A {@code match} on a borrow of the subject: an arm binds a borrow of the variant's value, and
   * an arm naming a union listed inside matches each of its variants and rebuilds that union's
   * value (by cloning) to bind it. Without {@code else} the match is exhaustive, as Keka has
   * checked.
   */
  private String emitVariantTest(
      Expr.If conditional, @Nullable TypeRef expected, @Nullable String elseBlock) {
    SymbolTable table = Objects.requireNonNull(symbolTable);
    Expr subjectExpr = Objects.requireNonNull(conditional.subject());
    ModelDef union = unionOf(subjectExpr);
    String unionRust = Naming.rustModelName(union.name());
    String subject = conditional.subjectName();
    StringBuilder sb = new StringBuilder("match &(").append(emit(subjectExpr)).append(") { ");
    for (Expr.IfArm arm : conditional.arms()) {
      if (arm.isCatchAll()) {
        String block = emitArmBlock(arm.block(), expected);
        if (arm.binding() == null) {
          sb.append("_ => ").append(block).append(", ");
          continue;
        }
        // The match is on a borrow of the subject, which may itself be a reference: rebind the
        // remaining value as a plain `&Union`.
        sb.append(arm.binding())
            .append(" => { let ")
            .append(arm.binding())
            .append(": &")
            .append(unionRust)
            .append(" = ")
            .append(arm.binding())
            .append("; ")
            .append(block)
            .append(" }, ");
        continue;
      }
      String variant =
          Objects.requireNonNull(table.resolveArm(union, Objects.requireNonNull(arm.variant())));
      ModelDef model = Objects.requireNonNull(table.model(variant));
      String block = emitArmBlock(arm.block(), expected);
      if (!model.isUnion()) {
        sb.append(unionRust)
            .append("::")
            .append(Naming.rustModelName(variant))
            .append("(")
            .append(arm.binding() == null ? "_" : arm.binding())
            .append(") => ")
            .append(block)
            .append(", ");
        continue;
      }
      String pattern = variantPattern(union, arm.variant());
      if (arm.binding() == null) {
        sb.append(pattern).append(" => ").append(block).append(", ");
        continue;
      }
      // A union listed inside: rebuild its own value from the matched variant, to bind it.
      String memberRust = Naming.rustModelName(model.name());
      String rebuild =
          table.variantsOf(model).stream()
              .map(
                  member ->
                      unionRust
                          + "::"
                          + Naming.rustModelName(member)
                          + "(__v) => "
                          + memberRust
                          + "::"
                          + Naming.rustModelName(member)
                          + "(__v.clone()),")
              .collect(java.util.stream.Collectors.joining(" "));
      sb.append(subject)
          .append(" @ (")
          .append(pattern)
          .append(") => { let ")
          .append(arm.binding())
          .append(" = &match ")
          .append(subject)
          .append(" { ")
          .append(rebuild)
          .append(" _ => unreachable!() }; ")
          .append(block)
          .append(" }, ");
    }
    if (elseBlock != null) {
      sb.append("_ => ").append(elseBlock).append(", ");
    }
    return sb.append("}").toString();
  }

  private static TypeRef plainType(TypeRef type) {
    return new TypeRef(type.name(), type.typeArgs(), type.grouperType(), false, false, false);
  }

  private String emitArrayElement(Expr element) {
    if (element instanceof Expr.VarUse varUse
        && (inputNames.contains(varUse.name()) || injectionNames.contains(varUse.name()))) {
      return "(*" + emitVarUse(varUse) + ").clone()";
    }
    return emit(element);
  }

  private String emitAdditionOperand(Expr operand, boolean left, boolean stringifyNumeric) {
    if (!left && operand instanceof Expr.StringLiteral stringLiteral) {
      return stringLiteral.javaText();
    }
    if (!left && stringifyNumeric && isNonStringValue(operand)) {
      // Joined to text: a number or bool computed here (a facet, a field of a bound variant, a
      // nested expression) is written as text.
      return "&format!(\"{}\", " + emit(operand) + ")";
    }
    if (operand instanceof Expr.MemberAccess && isStringValue(operand)) {
      // A model's string field is an owned `String`: join a borrow of it, or start from a copy.
      return left ? "(" + emit(operand) + ").clone()" : "&(" + emit(operand) + ")";
    }
    if (!(operand instanceof Expr.VarUse varUse)) {
      return emit(operand);
    }
    String type = boundaryTypeNames.get(varUse.name());
    if (type == null) {
      if (left && stringFacetNames.contains(varUse.name())) {
        // A computed string facet is `&String` (or an owned `String` for `local` facets), and
        // `&String + ..` doesn't compile; `to_string` yields an owned `String` for both. Right
        // operands need no change: `String + &String` deref-coerces.
        return emit(varUse) + ".to_string()";
      }
      return emit(operand);
    }
    String value = emit(varUse);
    if ("string".equals(type)) {
      return left ? "(*" + value + ").clone()" : value + ".as_str()";
    }
    String numericValue = "*" + value;
    return stringifyNumeric ? "&(" + numericValue + ").to_string()" : numericValue;
  }

  /**
   * Whether Keka knows the operand to be a plain number or bool that the input-based lowering below
   * does not already turn into text.
   */
  private boolean isStringValue(Expr operand) {
    TypeRef type = types == null ? null : types.typeOf(operand);
    return type != null && !type.errable() && ExprTypes.isNamed(type, "string");
  }

  private boolean isNonStringValue(Expr operand) {
    if (types == null
        || (operand instanceof Expr.VarUse use && boundaryTypeNames.containsKey(use.name()))) {
      return false;
    }
    TypeRef type = types.typeOf(operand);
    return type != null
        && !type.errable()
        && (ExprTypes.isNumeric(type) || ExprTypes.isNamed(type, "bool"));
  }

  private boolean isStringExpression(Expr expr) {
    if (expr instanceof Expr.StringLiteral) {
      return true;
    }
    if (expr instanceof Expr.VarUse varUse) {
      return "string".equals(boundaryTypeNames.get(varUse.name()))
          || stringFacetNames.contains(varUse.name());
    }
    if (expr instanceof Expr.MemberAccess) {
      return isStringValue(expr);
    }
    return expr instanceof Expr.BinaryOp binaryOp
        && "+".equals(binaryOp.operator())
        && isStringExpression(binaryOp.left());
  }

  private String emitVarUse(Expr.VarUse v) {
    if ("nil".equals(v.name())) {
      // keka's `nil` literal is just an identifier grammatically; Rust has no single
      // nameable "nil of any type" value, so it becomes a call to the prelude's generic `nil()`.
      return "crate::keka_rt::nil()";
    }
    String name = resolve(v.name());
    // `expr?` (errable-suffixed var-use) surfaces the underlying Result directly via the
    // Errable trait; a bare reference is just the value/binding itself.
    return v.errableSuffix() ? name + ".as_errable()" : name;
  }

  private static boolean isStringPrefix(Expr.ChainedCall call) {
    return call.accessor() == Accessor.DOT
        && call.call().calls().size() == 1
        && "first".equals(call.call().calls().get(0).name())
        && call.call().calls().get(0).args().size() == 1;
  }

  /**
   * Facets live on {@code inputs.}, injected dependencies on {@code deps.}; everything else (local
   * `let`-bound dependency results, lambda params) is already a bare local binding.
   */
  private String resolve(String name) {
    String id = name;
    if (injectionNames.contains(name)) {
      return "_deps." + id + ".get()";
    }
    if (inputNames.contains(name)) {
      return "_inputs." + id;
    }
    return id;
  }

  private String connector(Accessor accessor) {
    return (accessor.hasSoon() ? ".await" : "") + ".";
  }

  /** {@code standalone}: the chain starts with a bare call, not a method on a preceding value. */
  private String emitChain(Expr.FuncChain chain, boolean standalone) {
    List<Expr.Call> calls = chain.calls();
    List<Accessor> connectors = chain.connectors();
    String bare = standalone ? emitBareCall(calls.get(0)) : null;
    StringBuilder sb = new StringBuilder(bare != null ? bare : emitCall(calls.get(0)));
    for (int i = 1; i < calls.size(); i++) {
      sb.append(connector(connectors.get(i - 1))).append(emitCall(calls.get(i)));
    }
    return sb.toString();
  }

  /**
   * A bare call from a logic block calls a vajram: a {@code lang.math} function lowers to a native
   * operation; any other vajram to a synchronous batch-of-one call of its generated {@code call},
   * whose result is cloned out of the arena (a {@code Result} when the callee is errable). Null
   * when the call is not a vajram call.
   */
  private @Nullable String emitBareCall(Expr.Call call) {
    if (types == null || symbolTable == null || call.isNew() || call.isSpecial()) {
      return null;
    }
    var math = MathFunction.lookup(call.name(), types.imports());
    if (math.isPresent() && call.args().size() == math.get().arity()) {
      if (math.get() == MathFunction.ROUND) {
        TypeRef argument = types.typeOf(call.args().get(0));
        String rust =
            argument == null ? "f64" : TypeMapper.toRustValueType(ExprTypes.plain(argument));
        return "(crate::keka_rt::v::<"
            + rust
            + ", _>("
            + emit(call.args().get(0))
            + ").round() as i64)";
      }
      TypeRef type = types.typeOfBareCall(call);
      String method = math.get() == MathFunction.MAX ? "max" : "min";
      if (type == null) {
        return "("
            + emit(call.args().get(0))
            + ")."
            + method
            + "("
            + emit(call.args().get(1))
            + ")";
      }
      String rust = TypeMapper.toRustValueType(ExprTypes.plain(type));
      return "crate::keka_rt::v::<"
          + rust
          + ", _>("
          + emit(call.args().get(0))
          + ")."
          + method
          + "(crate::keka_rt::v::<"
          + rust
          + ", _>("
          + emit(call.args().get(1))
          + "))";
    }
    VajramFile callee = symbolTable.lookup(call.name());
    if (callee == null) {
      return null;
    }
    List<InputDecl> inputs = callee.vajram().inputs();
    StringBuilder fields = new StringBuilder();
    for (int i = 0; i < inputs.size(); i++) {
      InputDecl input = inputs.get(i);
      Expr value = null;
      if (call.named()) {
        int at = call.argNames().indexOf(input.name());
        value = at < 0 ? null : call.args().get(at);
      } else if (i < call.args().size()) {
        value = call.args().get(i);
      }
      if (value == null) {
        continue;
      }
      String rust = TypeMapper.toRustValueType(input.type());
      fields
          .append(input.name())
          .append(": <_ as std::borrow::Borrow<")
          .append(rust)
          .append(">>::borrow(&(")
          .append(emit(value))
          .append(")), ");
    }
    String module = RustEmitter.calleeModule(callee, call.name());
    String result =
        module
            + "::call(vec!["
            + module
            + "::"
            + Naming.capitalize(callee.vajram().name())
            + "Inputs { "
            + fields
            + "}], _arena, _context).into_iter().next().unwrap()";
    return symbolTable.isErrable(callee)
        ? "(" + result + ").map(|__v| (*__v).clone())"
        : "(*" + result + ").clone()";
  }

  private String emitCall(Expr.Call call) {
    String callee;
    if (call.isSpecial()) {
      // `#name(...)` / `new #name(...)` both construct a facet-group key value; must be checked
      // before the plain `isNew()` branch below since grouper names like `req` could clash with
      // Rust names
      // and can't appear before `::` the way a type name normally would.
      callee = Naming.capitalize(call.name()) + "Key::new";
    } else if (call.isNew()
        && call.args().isEmpty()
        && symbolTable != null
        && symbolTable.model(call.name()) != null) {
      return emitNewModel(call.name(), List.of());
    } else if (call.isNew()) {
      callee = rustTypeName(call.name()) + "::new";
    } else {
      // A call's own name is a method/function name, not a variable reference - only bare
      // VarUse identifiers resolve against inputs/deps.
      callee = call.name();
    }
    String args = call.args().stream().map(this::emit).reduce((a, b) -> a + ", " + b).orElse("");
    return callee + "(" + args + ")";
  }

  /**
   * A lambda as a Rust closure. Input and output types are left for {@code rustc} to infer from
   * where the closure is used; a {@code *vj} lambda becomes an {@code FnMut} closure by inference.
   */
  private String emitLambda(Expr.Lambda lambda) {
    String inputs =
        lambda.inputs().stream()
            .map(Expr.Lambda.Input::name)
            .reduce((a, b) -> a + ", " + b)
            .orElse("");
    return "(|"
        + inputs
        + "| { "
        + emitBlockBody(lambda.body().statements(), lambda.body().yield())
        + " })";
  }

  /** Shared by lambda bodies and Vajram output logic blocks: statements, then a trailing value. */
  public String emitBlockBody(List<Statement> statements, @Nullable YieldStatement yield) {
    StringBuilder sb = new StringBuilder();
    for (Statement statement : statements) {
      sb.append(emitStatement(statement)).append(' ');
    }
    if (yield != null) {
      sb.append(emitYieldValue(yield));
    }
    return sb.toString();
  }

  /**
   * Shared by Vajram output logic blocks: statements, then the trailing value allocated into {@code
   * arena} - the output arena `call` was handed by its caller - so it survives past this Vajram's
   * own return, per the {@code `local}-vs-default rule described on {@link
   * TypeMapper#toRustOwnedType}.
   */
  public String emitOwnedBlockBody(
      List<Statement> statements, @Nullable YieldStatement yield, boolean errable) {
    StringBuilder sb = new StringBuilder();
    for (Statement statement : statements) {
      if (errable && statement instanceof Statement.Fail t) {
        // Fails only this input: the caller wraps the body in a `'__item` labeled block.
        sb.append("break '__item Err(").append(emitFailure(t.value())).append(");");
      } else {
        sb.append(emitStatement(statement));
      }
      sb.append(' ');
    }
    String value;
    if (yield == null) {
      value = "_arena.alloc(())";
    } else if (yield.values().size() == 1 && yield.values().get(0) instanceof Expr.VarUse varUse) {
      String name = emit(varUse);
      // A `local` facet is a plain owned value with no arena lifetime of its own, and an input
      // is only borrowed for the independent `'i` - both must be re-homed into the output arena
      // to survive past this Vajram's return. Anything else (an injection or non-local facet) is
      // already a `&'a T` tied to the output arena.
      if (isLocalFacetName(varUse.name())) {
        value = "_arena.alloc(" + name + ")";
      } else if (inputNames.contains(varUse.name())) {
        value = "_arena.alloc((*" + name + ").clone())";
      } else {
        value = name;
      }
    } else if (yield.values().size() == 1
        && outputType != null
        && (yield.values().get(0) instanceof Expr.If
            || convertsTo(yield.values().get(0), outputType))) {
      value = "_arena.alloc(" + emitAs(yield.values().get(0), outputType) + ")";
    } else {
      Expr only = yield.values().size() == 1 ? yield.values().get(0) : null;
      // A model field read is a place behind a reference: clone it into the output arena.
      value =
          only instanceof Expr.MemberAccess access && access.accessor() == Accessor.DOT
              ? "_arena.alloc((" + emitYieldValue(yield) + ").clone())"
              : "_arena.alloc(" + emitYieldValue(yield) + ")";
    }
    sb.append(errable ? "Ok(" + value + ")" : value);
    return sb.toString();
  }

  private String emitYieldValue(YieldStatement yield) {
    if (yield.values().size() == 1) {
      return emit(yield.values().get(0));
    }
    return "("
        + yield.values().stream().map(this::emit).reduce((a, b) -> a + ", " + b).orElse("")
        + ")";
  }

  private String emitStatement(Statement statement) {
    if (statement instanceof Statement.Assign a) {
      return "let " + a.decl().name() + " = " + emitAs(a.value(), a.decl().type()) + ";";
    } else if (statement instanceof Statement.Expression e) {
      return emit(e.value()) + ";";
    } else if (statement instanceof Statement.Fail t) {
      return "return Err(" + emitFailure(t.value()) + ");";
    }
    throw new IllegalStateException("Unhandled statement kind: " + statement.getClass());
  }

  private static String rustTypeName(String name) {
    return name;
  }
}
