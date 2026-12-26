package com.flipkart.krystal.vajram.ext.sql.vertx.samples.users.clause;

import com.flipkart.krystal.model.ModelRoot;
import com.flipkart.krystal.model.PlainJavaObject;
import com.flipkart.krystal.model.SupportedModelProtocol;
import com.flipkart.krystal.vajram.ext.sql.lang.operators.logical.SqlOrPredicate;

/**
 * WHERE predicate: {@code orderTime} is within a range, or {@code amountCents} is above a value.
 */
@ModelRoot
@SupportedModelProtocol(PlainJavaObject.class)
public interface OrderTimeInRangeOrAmountPredicate extends SqlOrPredicate {
  OrderTimeIsInRange orWithTime();

  OrderAmountGtPredicate orWithAmount();

  static OrderTimeInRangeOrAmountPredicate_Immut.Builder _builder() {
    return OrderTimeInRangeOrAmountPredicate_ImmutPojo._builder();
  }
}
