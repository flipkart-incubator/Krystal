package com.flipkart.krystal.keka.rust.ast;

/** Grammar rule {@code statement}: a facet assignment, expression statement, or throw. */
public sealed interface Statement {

  record Assign(InputDecl decl, Expr value) implements Statement {}

  record Expression(Expr value) implements Statement {}

  /** {@code err new Model(...);}: fails the element with an error model's value. */
  record Fail(Expr value) implements Statement {}
}
