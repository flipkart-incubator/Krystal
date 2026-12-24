// Part of the keka_rt prelude bundled with keka-rust-compiler. Copied verbatim into
// every generated crate's `src/keka_rt/` - see RustCompilerMain.

use crate::keka_rt::VajramError;

/// keka's `same`: physical sameness. Two values are `same` when nothing can tell them apart: a
/// value model by its contents (every field `same`), an object by identity. Floats compare
/// bitwise, so `NaN same NaN` holds and `0.0 same -0.0` does not. Generated models implement it.
pub trait Same {
    fn same(&self, other: &Self) -> bool;
}

macro_rules! same_by_eq {
    ($($t:ty),*) => { $(impl Same for $t { fn same(&self, other: &Self) -> bool { self == other } })* };
}

same_by_eq!(bool, i8, i16, i32, i64, i128, u8, u16, u32, u64, u128, String, ());

impl Same for f32 {
    fn same(&self, other: &Self) -> bool {
        self.to_bits() == other.to_bits()
    }
}

impl Same for f64 {
    fn same(&self, other: &Self) -> bool {
        self.to_bits() == other.to_bits()
    }
}

impl<T: Same + ?Sized> Same for &T {
    fn same(&self, other: &Self) -> bool {
        (**self).same(*other)
    }
}

impl<T: Same> Same for Vec<T> {
    fn same(&self, other: &Self) -> bool {
        self.len() == other.len() && self.iter().zip(other).all(|(a, b)| a.same(b))
    }
}

impl<T: Same> Same for Result<T, VajramError> {
    fn same(&self, other: &Self) -> bool {
        match (self, other) {
            (Ok(a), Ok(b)) => a.same(b),
            (Err(a), Err(b)) => a == b,
            _ => false,
        }
    }
}

// Sets and maps hold only hashable, so float-free, values: their own equality is sameness.
impl<T: Eq + std::hash::Hash> Same for std::collections::HashSet<T> {
    fn same(&self, other: &Self) -> bool {
        self == other
    }
}

impl<K: Eq + std::hash::Hash, V: PartialEq> Same for std::collections::HashMap<K, V> {
    fn same(&self, other: &Self) -> bool {
        self == other
    }
}
