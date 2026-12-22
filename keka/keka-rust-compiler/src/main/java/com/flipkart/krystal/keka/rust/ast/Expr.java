package com.flipkart.krystal.keka.rust.ast;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * keka expression AST (grammar rule {@code expr} and the rules it composes: {@code func_chain},
 * {@code func_call}/{@code func_call_in_output_logic}, {@code accessor}).
 *
 * <p>Per the confirmed compiler strategy, this is intentionally a thin, structural AST: it
 * preserves just enough shape to (a) desugar keka's own operators ({@code ?}, {@code ~}, {@code *})
 * and (b) re-print method-call chains almost verbatim as Rust, since Rust supports the same fluent
 * {@code a.b().c()} syntax as Java. The compiler does not model what any given method call "means"
 * beyond that.
 */
public sealed interface Expr {

  /** A bare identifier reference, e.g. {@code userId}, or {@code nil} (which is just an id). */
  record VarUse(String name, boolean errableSuffix) implements Expr {}

  record StringLiteral(String javaText) implements Expr {}

  record IntLiteral(String text) implements Expr {}

  /** A float literal, e.g. {@code 0.5}, {@code -2.5}, {@code 1e-3}. */
  record FloatLiteral(String text) implements Expr {}

  record BoolLiteral(boolean value) implements Expr {}

  /** An ordered array literal, e.g. {@code ["first", "second"]}. */
  record Array(List<Expr> elements) implements Expr {}

  record Not(Expr operand) implements Expr {}

  /** {@code neg x}: numeric negation. */
  record Neg(Expr operand) implements Expr {}

  /**
   * A lambda: a vajram without a name, e.g. {@code vj (x) x mul 2} or {@code vj (u: User): bool {
   * u.age ge 18 }}. {@code body} is its block; an expression body ({@code blockBody} false) is a
   * block with no statements whose value is that expression. {@code output} is the written output
   * type, or null when it is inferred. {@code mutating} is the {@code *} of {@code *vj}: the lambda
   * mutates what it captures.
   */
  record Lambda(
      List<Input> inputs,
      @Nullable TypeRef output,
      boolean mutating,
      LogicBlock body,
      boolean blockBody)
      implements Expr {

    /**
     * An input of a lambda; {@code type} is null when it is left to be inferred. {@code name} is
     * unique within the compilation ({@code x__3}); {@link #writtenName} is the name in the source.
     */
    public record Input(String name, @Nullable TypeRef type) {

      public String writtenName() {
        int marker = name.lastIndexOf("__");
        return marker < 0 ? name : name.substring(0, marker);
      }
    }
  }

  /** {@code left + right} or {@code left == right}. */
  record BinaryOp(Expr left, String operator, Expr right) implements Expr {}

  /** {@code expr :: ID} - a method reference. */
  record MethodRef(Expr target, String member) implements Expr {}

  /** {@code expr accessor ID} - a field/property access continuing a chain. */
  record MemberAccess(Expr target, Accessor accessor, String member) implements Expr {}

  /** {@code expr accessor func_chain} - a method-call chain continuing off a prior expression. */
  record ChainedCall(Expr target, Accessor accessor, FuncChain call) implements Expr {}

  /** {@code new Model(field = value; ...)}: creates a model by naming its fields. */
  record NewModel(String name, List<NewModel.Argument> arguments) implements Expr {

    public record Argument(String name, Expr value) {}
  }

  /**
   * {@code if (condition) { block } ... else { block }}: arms are tried in order and the first that
   * holds runs its block. With {@code subject} null, there is one arm and its {@code test} is any
   * bool condition. Otherwise every arm tests {@code subject operator operand}: {@code operator} is
   * {@code "isa"} (a variant test), {@code "same"}, or a comparison's Rust spelling ({@code ==},
   * {@code <}, ...), negated when {@code negated}. {@code elseBlock} is null for an exhaustive
   * {@code isa} test. {@code subjectName} is a name unique within the compilation under which the
   * evaluated subject is held while the arms are tried.
   */
  record If(
      @Nullable Expr subject,
      @Nullable String operator,
      boolean negated,
      List<IfArm> arms,
      @Nullable LogicBlock elseBlock,
      String subjectName)
      implements Expr {

    public static final String ISA = "isa";

    /** The operator of an {@code if (x? isa ...)} that handles an errable value. */
    public static final String HANDLE = "isa?";

    public boolean isVariantTest() {
      return ISA.equals(operator);
    }

    /** Whether this {@code if} handles an errable subject: {@code if (x? isa ...)}. */
    public boolean isHandle() {
      return HANDLE.equals(operator);
    }

    /** Whether there is one arm with a plain bool condition. */
    public boolean isCondition() {
      return subject == null;
    }
  }

  /**
   * One arm of an {@link If}. For an {@code isa} test, {@code variant} names the variant and {@code
   * binding} (null for {@code _}) the name its value is bound to in {@code block}, made unique
   * within the compilation; {@code test} is null. A catch-all arm ({@code v)} or {@code _)}) has no
   * variant. Otherwise {@code test} is the arm's operand (or, for a plain condition, the whole
   * condition).
   */
  record IfArm(
      @Nullable Expr test,
      @Nullable String variant,
      @Nullable String binding,
      LogicBlock block,
      ArmKind kind) {

    public IfArm(
        @Nullable Expr test, @Nullable String variant, @Nullable String binding, LogicBlock block) {
      this(test, variant, binding, block, ArmKind.VALUE);
    }

    /** An {@code isa} arm with no type: it matches every variant the arms before it did not. */
    public boolean isCatchAll() {
      return test == null && variant == null && kind != ArmKind.NIL;
    }
  }

  /**
   * What an arm of an {@code if (x? isa ...)} matches: the value, an error (an arm in the {@code
   * err} group), or {@code nil}. Arms of every other {@code if} match values.
   */
  enum ArmKind {
    VALUE,
    ERROR,
    NIL
  }

  /**
   * {@code subject isa Variant}, or {@code subject not isa Variant}, as a bool. {@code binding} is
   * set only when a name was written ({@code p isa c: Card}), which is allowed only as an {@code
   * if} arm's condition (where the arm becomes an {@link IfArm} instead).
   */
  record IsTest(Expr subject, String variant, @Nullable String binding, boolean negated)
      implements Expr {}

  /** A reference to a {@code #groupName} facet grouper used as a value. */
  record GrouperRef(String name) implements Expr {}

  /**
   * One call in a method chain: {@code name(args)}. Covers both {@code func_call} and {@code
   * func_call_in_output_logic}.
   */
  record Call(String name, List<Expr> args, boolean isNew, boolean isSpecial, List<String> argNames)
      implements Expr {

    public Call(String name, List<Expr> args, boolean isNew, boolean isSpecial) {
      this(name, args, isNew, isSpecial, List.of());
    }

    /**
     * Arguments written {@code name = value}: {@code argNames.get(i)} names {@code args.get(i)}.
     */
    public boolean named() {
      return !argNames.isEmpty();
    }
  }

  /** {@code (call accessor)* call} - a standalone chain of calls not hanging off a prior expr. */
  record FuncChain(List<Call> calls, List<Accessor> connectors) implements Expr {}
}
