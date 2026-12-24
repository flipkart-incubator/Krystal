package com.flipkart.krystal.vajram.ext.sql.vertx.samples.users.statement;

import static com.flipkart.krystal.annos.ComputeDelegationMode.SYNC;
import static com.flipkart.krystal.vajram.ext.sql.lang.ORDER.Direction.DESC;

import com.flipkart.krystal.annos.CallGraphDelegationMode;
import com.flipkart.krystal.vajram.Trait;
import com.flipkart.krystal.vajram.TraitDef;
import com.flipkart.krystal.vajram.ext.sql.lang.LIMIT;
import com.flipkart.krystal.vajram.ext.sql.lang.ORDER;
import com.flipkart.krystal.vajram.ext.sql.lang.SELECT;
import com.flipkart.krystal.vajram.ext.sql.lang.SQL;
import com.flipkart.krystal.vajram.ext.sql.lang.SqlDialect;
import com.flipkart.krystal.vajram.ext.sql.vertx.samples.users.clause.OrderWithItems;
import java.util.List;

/** Fetches the 3 most recent orders with their line items, without a WHERE clause. */
@SQL(dialect = SqlDialect.POSTGRESQL_18)
@SELECT
@Trait
@CallGraphDelegationMode(SYNC)
public interface GetRecentOrdersWithItems
    extends TraitDef<@ORDER(by = "orderTime", direction = DESC) @LIMIT(3) List<OrderWithItems>> {
  interface _Inputs {}
}
