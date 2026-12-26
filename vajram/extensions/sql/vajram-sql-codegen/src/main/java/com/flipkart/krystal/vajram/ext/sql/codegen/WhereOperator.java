package com.flipkart.krystal.vajram.ext.sql.codegen;

import com.flipkart.krystal.vajram.ext.sql.codegen.SqlQueryModel.WhereColumn;
import com.flipkart.krystal.vajram.ext.sql.codegen.SqlQueryModel.WhereLeaf;
import com.palantir.javapoet.CodeBlock;

/**
 * Generates the code for one condition of a WHERE clause: the SQL of the condition, and the values
 * of its parameters. Both must agree on the number of parameters and on their order.
 *
 * <p>This interface is sealed because an operator which breaks this contract can make a query
 * silently return wrong rows. New operators must be added to this module, along with the annotation
 * which selects them in {@link SqlModelParser#resolveComparisonOperator}.
 */
public sealed interface WhereOperator permits SimpleWhereOperator, RangeWhereOperator {

  /**
   * Returns a java expression which computes the SQL of the condition, and moves {@code paramIndex}
   * past the parameters of the condition.
   *
   * <p>The computed SQL must be safe to join with other conditions using {@code AND}. So an
   * operator whose SQL contains a top-level {@code OR} must enclose it in parentheses. The
   * parentheses must be a part of the SQL text, and not of the java expression.
   */
  CodeBlock toSql(String columnRef, WhereLeaf leaf, WhereColumn col, SqlParamIndex paramIndex);

  /**
   * Returns a java expression for the value of the parameter of the condition. If {@link
   * #hasDynamicParamCount()} is true, the expression computes a {@link java.util.List} of values
   * instead, which has one element for each placeholder in the SQL.
   */
  CodeBlock getJavaParamAccessor(WhereLeaf leaf, WhereColumn col);

  /**
   * Returns true if the number of parameters of the condition is known only at run time, and false
   * if the condition always has exactly one parameter.
   */
  boolean hasDynamicParamCount();
}
