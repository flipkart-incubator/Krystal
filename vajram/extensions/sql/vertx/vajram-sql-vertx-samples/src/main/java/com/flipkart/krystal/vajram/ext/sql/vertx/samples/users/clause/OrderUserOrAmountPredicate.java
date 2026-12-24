package com.flipkart.krystal.vajram.ext.sql.vertx.samples.users.clause;

import com.flipkart.krystal.model.ModelRoot;
import com.flipkart.krystal.model.PlainJavaObject;
import com.flipkart.krystal.model.SupportedModelProtocol;
import com.flipkart.krystal.vajram.ext.sql.lang.operators.logical.SqlOrPredicate;

/** WHERE predicate: {@code ((userId = $1) OR (amountCents > $2))}. */
@ModelRoot
@SupportedModelProtocol(PlainJavaObject.class)
public interface OrderUserOrAmountPredicate extends SqlOrPredicate {
  OrderUserIdEquals orWithUserId();

  OrderAmountGtPredicate orWithAmount();

  static OrderUserOrAmountPredicate_Immut.Builder _builder() {
    return OrderUserOrAmountPredicate_ImmutPojo._builder();
  }
}
