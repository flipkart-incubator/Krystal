package com.flipkart.krystal.keka.rust.ast;

import java.util.Collections;
import java.util.List;

/**
 * How one (or more, comma-grouped) of a dependency's inputs is resolved: either a plain expression
 * list ({@code dep_input_resolver_stat}) or a computed logic block ({@code
 * dep_input_resolver_func}). {@code fanout} marks the {@code =*} form which produces one dependency
 * invocation per element instead of a single one.
 */
public sealed interface DepInputResolver {

  List<String> targetInputs();

  boolean fanout();

  /**
   * {@code mutableBorrows.get(i)}: whether {@code values.get(i)} was written {@code *x} - passed to
   * the dependency as a write borrow.
   */
  record Stat(
      List<String> targetInputs, boolean fanout, List<Expr> values, List<Boolean> mutableBorrows)
      implements DepInputResolver {

    public Stat(List<String> targetInputs, boolean fanout, List<Expr> values) {
      this(targetInputs, fanout, values, Collections.nCopies(values.size(), false));
    }

    public boolean isMutableBorrow(int index) {
      return index < mutableBorrows.size() && mutableBorrows.get(index);
    }
  }

  record Func(List<String> targetInputs, boolean fanout, LogicBlock body)
      implements DepInputResolver {}
}
