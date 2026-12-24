// Part of the keka_rt prelude bundled with keka-rust-compiler. Copied verbatim into
// every generated crate's `src/keka_rt/` - see RustCompilerMain.

mod errable;
mod error;
mod same;

pub use errable::{Errable, ErrableBatch};
pub use error::{DivideByZero, ErrModel, ErrValue, Overflow, Unknown, VajramError, lang_errors, nil};
pub use same::Same;

/// One element of a `Call<_, T>...` fanout: a response paired with the request that produced it.
#[derive(Debug, Clone)]
pub struct Call<Q, R> {
    pub req: Q,
    pub resp: R,
}

use std::rc::Rc;
use std::{any::Any, cell::RefCell, collections::HashMap};

/// Per-vajram-call-chain bump arena. Every non-`local` facet value (and a Vajram's own output) is
/// allocated here instead of behind an `Rc`; the arena - and everything transient allocated into
/// it - is reclaimed in bulk when the scope that owns it (a `let arena = Arena::new();` local, or
/// one shared per top-level request) goes out of scope. Facets marked `` `local `` never touch an
/// arena at all - they're plain owned Rust values freed by ordinary drop when their Vajram returns.
pub type Arena = bumpalo::Bump;

#[derive(Clone, Debug, Eq, Hash, PartialEq)]
pub struct InjectionKey {
    pub type_name: String,
    pub selectors: Vec<String>,
}

impl InjectionKey {
    pub fn new(type_name: &str, selectors: &[&str]) -> Self {
        Self {
            type_name: type_name.to_owned(),
            selectors: selectors.iter().map(|s| (*s).to_owned()).collect(),
        }
    }
}

pub trait Provider<T: ?Sized> {
    fn get(&self) -> Rc<T>;
}

/// DI singletons (`Injector`, `Provider`, and `AppContext`'s own internals below) are process/
/// request-scoped, not per-vajram-call memory, so they intentionally stay `Rc`-based - out of
/// scope for the arena/lifetime change. `AppContext` itself is now threaded around by plain
/// reference (`&AppContext<I>`) instead of `Rc<AppContext<I>>`, since nothing spawns detached
/// tasks anymore that would need a `'static` owned handle to it.
pub trait Injector: Sized {
    fn get_provider<T: ?Sized + 'static>(&self, key: InjectionKey, context: &AppContext<Self>) -> Rc<dyn Provider<T>>;
}

pub struct DefaultInjector {
    providers: HashMap<InjectionKey, Rc<dyn Any>>,
}

struct StdOutProvider;

impl Provider<dyn ConsoleWriter> for StdOutProvider {
    fn get(&self) -> Rc<dyn ConsoleWriter> {
        Rc::new(StdOut)
    }
}

impl Default for DefaultInjector {
    fn default() -> Self {
        let mut providers: HashMap<InjectionKey, Rc<dyn Any>> = HashMap::new();
        let provider: Rc<dyn Provider<dyn ConsoleWriter>> = Rc::new(StdOutProvider);
        providers.insert(InjectionKey::new("lang.process.ConsoleWriter", &[]), Rc::new(provider));
        Self { providers }
    }
}

impl Injector for DefaultInjector {
    fn get_provider<T: ?Sized + 'static>(&self, key: InjectionKey, _context: &AppContext<Self>) -> Rc<dyn Provider<T>> {
        self.providers
            .get(&key)
            .and_then(|provider| provider.downcast_ref::<Rc<dyn Provider<T>>>())
            .cloned()
            .unwrap_or_else(|| panic!("no provider registered for injection key {:?}", key))
    }
}

pub struct AppContext<I: Injector> {
    injector: Rc<I>,
    injections: RefCell<HashMap<String, Rc<dyn Any>>>,
}

impl<I: Injector> AppContext<I> {
    pub fn new(injector: Rc<I>) -> Self {
        Self {
            injector,
            injections: RefCell::new(HashMap::new()),
        }
    }
    pub fn injector(&self) -> &I {
        self.injector.as_ref()
    }

    pub fn injection_instance<T: Any>(&self, key: &str, create: impl FnOnce() -> Rc<T>) -> Rc<T> {
        if let Some(instance) = self.injections.borrow().get(key) {
            return Rc::clone(instance.downcast_ref::<Rc<T>>().expect("injection key has an incompatible type"));
        }
        let instance = create();
        self.injections.borrow_mut().insert(key.to_owned(), Rc::new(Rc::clone(&instance)));
        instance
    }
}

/// Host-provided writer used by `lang.Process.ConsoleWriter` injections.
pub trait ConsoleWriter {
    fn println(&self, message: String);
}

/// Standard-output implementation of [`ConsoleWriter`].
pub struct StdOut;

impl ConsoleWriter for StdOut {
    fn println(&self, message: String) {
        println!("{}", message);
    }
}

/// Operators on built-in types (see "Operators" in the language spec). Operands may arrive as
/// values or as references, so `v::<T, _>(x)` reads either as a `T`.
pub trait AsVal<T> {
    fn val(self) -> T;
}

impl<T: Copy> AsVal<T> for T {
    fn val(self) -> T {
        self
    }
}

impl<T: Copy> AsVal<T> for &T {
    fn val(self) -> T {
        *self
    }
}

pub fn v<T: Copy, A: AsVal<T>>(a: A) -> T {
    a.val()
}

/// Integer arithmetic that reports overflow and division by zero instead of panicking.
pub trait CheckedInt: Copy {
    fn checked_add_k(self, other: Self) -> Option<Self>;
    fn checked_sub_k(self, other: Self) -> Option<Self>;
    fn checked_mul_k(self, other: Self) -> Option<Self>;
    fn checked_div_k(self, other: Self) -> Option<Self>;
    fn checked_rem_k(self, other: Self) -> Option<Self>;
}

macro_rules! checked_int {
    ($($t:ty),*) => {$(
        impl CheckedInt for $t {
            fn checked_add_k(self, other: Self) -> Option<Self> { self.checked_add(other) }
            fn checked_sub_k(self, other: Self) -> Option<Self> { self.checked_sub(other) }
            fn checked_mul_k(self, other: Self) -> Option<Self> { self.checked_mul(other) }
            fn checked_div_k(self, other: Self) -> Option<Self> { self.checked_div(other) }
            fn checked_rem_k(self, other: Self) -> Option<Self> { self.checked_rem(other) }
        }
    )*};
}

checked_int!(i32, i64, i128, u32, u64, u128);

/// Integer `+`, `sub` and `mul`: overflow fails the element.
pub fn add<T: CheckedInt>(a: T, b: T) -> Result<T, VajramError> {
    a.checked_add_k(b).ok_or_else(|| VajramError::of(Overflow))
}

pub fn sub<T: CheckedInt>(a: T, b: T) -> Result<T, VajramError> {
    a.checked_sub_k(b).ok_or_else(|| VajramError::of(Overflow))
}

pub fn mul<T: CheckedInt>(a: T, b: T) -> Result<T, VajramError> {
    a.checked_mul_k(b).ok_or_else(|| VajramError::of(Overflow))
}

/// Integer `div` and `rem` are errable: they fail on a zero divisor (and on overflow).
pub fn div<T: CheckedInt>(a: T, b: T) -> Result<T, VajramError> {
    a.checked_div_k(b).ok_or_else(|| VajramError::of(DivideByZero))
}

pub fn rem<T: CheckedInt>(a: T, b: T) -> Result<T, VajramError> {
    a.checked_rem_k(b).ok_or_else(|| VajramError::of(DivideByZero))
}
