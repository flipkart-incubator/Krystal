# Keka Design Patterns

Patterns for designing APIs with the features of the [Keka language](KEKA_LANGUAGE_SPEC.AI.md). They are conventions, not
language features: the compiler does not require them.

## Makers

A **maker** is an ordinary vajram that constructs a value of a model in one particular way. A model can offer several
makers, one for each way of building it.

* For a value model, a maker returns the constructed value. Its `start` is pure, so it does not matter which block runs
  it. Returning the value copies nothing: [destination passing](KEKA_LANGUAGE_SPEC.AI.md#scopes) allocates it directly in
  the caller's scope.
* For an object model, a maker returns the constructed resource. For a
  [`` `explicitEnd(Must) ``](KEKA_LANGUAGE_SPEC.AI.md#explicit-end) model, returning it transfers ownership, and with
  it the obligation to end it, to the caller.
* A `` `obj `` maker can also return a configuration value instead, and let the caller construct the resource in its
  own block.

```keka
vj moneyFromText(textNotation: string): Money~ { ... }                  // "150 INR"
vj moneyFromDb(currency: string): Money~ inject (db: DB) { ... }

vj beginTransfer(...): *Transaction~ { ... }                           // the caller must commit or roll back
vj transferTxConfig(...): TxConfig~ { ... }                            // no transaction exists yet

vj transfer(...): void~ {
  tx: *Transaction = beginTransfer(...);
  ...
  tx.commit()
}
```
