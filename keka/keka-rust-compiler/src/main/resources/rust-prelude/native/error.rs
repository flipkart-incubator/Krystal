// Part of the keka_rt prelude bundled with keka-rust-compiler. Copied verbatim into
// every generated crate's `src/keka_rt/` - see RustCompilerMain.

use std::any::Any;
use std::fmt;
use std::hash::{Hash, Hasher};
use std::rc::Rc;

/// Marks a generated error model (a model declared with `err`). Only error models can be thrown.
pub trait ErrModel: fmt::Debug + PartialEq + Any {}

/// An error model behind a pointer: what a `VajramError` holds.
pub trait ErrValue: fmt::Debug {
    fn as_any(&self) -> &dyn Any;
    fn eq_dyn(&self, other: &dyn ErrValue) -> bool;
}

impl<E: ErrModel> ErrValue for E {
    fn as_any(&self) -> &dyn Any {
        self
    }

    fn eq_dyn(&self, other: &dyn ErrValue) -> bool {
        other.as_any().downcast_ref::<E>().map_or(false, |other| self == other)
    }
}

/// The error side of every keka errable (`T?`) value, mapped to `Result<T, VajramError>`: an error
/// model, or keka's `nil` (an absent value, which is not an error).
///
/// It is `PartialEq`, `Eq` and `Hash` so that models with errable fields can be compared and hashed.
/// Errors are equal when they are the same model with equal fields; the hash uses only the model.
#[derive(Clone)]
pub struct VajramError {
    error: Option<Rc<dyn ErrValue>>,
}

impl VajramError {
    /// An error the runtime raises for a failure it has no error model for.
    pub fn new(message: impl Into<String>) -> Self {
        Self::of(Unknown { message: message.into() })
    }

    /// Wraps an error model.
    pub fn of<E: ErrModel>(error: E) -> Self {
        Self { error: Some(Rc::new(error)) }
    }

    pub fn is_nil(&self) -> bool {
        self.error.is_none()
    }

    /// Backs keka's `nil` literal - see the free function `nil()` below.
    pub fn nil() -> Self {
        Self { error: None }
    }

    /// The error model, if this is one of type `E`.
    pub fn downcast_ref<E: ErrModel>(&self) -> Option<&E> {
        self.error.as_ref().and_then(|error| error.as_any().downcast_ref::<E>())
    }
}

impl PartialEq for VajramError {
    fn eq(&self, other: &Self) -> bool {
        match (&self.error, &other.error) {
            (None, None) => true,
            (Some(a), Some(b)) => a.eq_dyn(b.as_ref()),
            _ => false,
        }
    }
}

impl Eq for VajramError {}

impl Hash for VajramError {
    fn hash<H: Hasher>(&self, state: &mut H) {
        self.error.as_ref().map(|error| error.as_any().type_id()).hash(state);
    }
}

impl fmt::Debug for VajramError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match &self.error {
            None => write!(f, "nil"),
            Some(error) => write!(f, "{:?}", error),
        }
    }
}

impl fmt::Display for VajramError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        fmt::Debug::fmt(self, f)
    }
}

impl std::error::Error for VajramError {}

impl<E: ErrModel> From<E> for VajramError {
    fn from(error: E) -> Self {
        Self::of(error)
    }
}

impl From<&str> for VajramError {
    fn from(s: &str) -> Self {
        Self::new(s)
    }
}

impl From<String> for VajramError {
    fn from(s: String) -> Self {
        Self::new(s)
    }
}

/// Generic stand-in for keka's `nil` literal; `T` is inferred from the call site since
/// Rust has no single nameable "nil of any type" value the way keka does.
pub fn nil<T>() -> Result<T, VajramError> {
    Err(VajramError::nil())
}

/// The error models the language raises (`lang.errors`). Every generated module imports them, so
/// an `err` arm can name them.
pub mod lang_errors {
    use super::ErrModel;

    macro_rules! unit_errors {
        ($($(#[$doc:meta])* $name:ident),*) => {$(
            $(#[$doc])*
            #[derive(Debug, Clone, PartialEq)]
            pub struct $name;
            impl ErrModel for $name {}
        )*};
    }

    unit_errors!(
        /// Integer `+`, `sub` or `mul` overflowed.
        Overflow,
        /// Integer `div` or `rem` by zero.
        DivideByZero,
        /// Delegated work did not finish before its deadline.
        DeadlineExceeded,
        /// Delegated work could not be started or reached, and may succeed later.
        Unavailable,
        /// A quota, rate limit or queue was full.
        ResourceExhausted,
        /// A later task waited too long before any worker started it.
        ScheduleTimeout,
        /// The worker running a later task stopped reporting progress.
        HeartbeatTimeout,
        /// The runtime retried a later task and gave up.
        RetriesExhausted,
        /// A later task's stored inputs, state or output exceeded the store's limit.
        PayloadTooLarge,
        /// A later task was resumed by code that cannot continue its stored state.
        VersionMismatch,
        /// Nonlocal: the program could not allocate memory.
        OutOfMemory,
        /// Nonlocal: a thread's stack was exhausted.
        StackOverflow,
        /// Nonlocal: the work was cancelled from outside.
        Cancelled
    );

    /// Reading a `List` at an index outside it.
    #[derive(Debug, Clone, PartialEq)]
    pub struct IndexOutOfBounds {
        pub index: i64,
        pub size: i64,
    }
    impl ErrModel for IndexOutOfBounds {}

    /// Delegated work failed with an error that has no error model.
    #[derive(Debug, Clone, PartialEq)]
    pub struct Unknown {
        pub message: String,
    }
    impl ErrModel for Unknown {}

    /// A later task was stopped from outside.
    #[derive(Debug, Clone, PartialEq)]
    pub struct Terminated {
        pub reason: String,
    }
    impl ErrModel for Terminated {}

    /// Nonlocal: a fault in the runtime itself.
    #[derive(Debug, Clone, PartialEq)]
    pub struct RuntimeFault {
        pub message: String,
    }
    impl ErrModel for RuntimeFault {}
}

pub use lang_errors::{DivideByZero, Overflow, Unknown};
