use crate::keka_rt::VajramError;
#[allow(non_snake_case)]
pub trait Errable<T> {
    fn valuePresent(&self) -> bool;
    fn valueAbsent(&self) -> bool { !self.valuePresent() }
    fn errorPresent(&self) -> bool;
    fn errorAbsent(&self) -> bool { !self.errorPresent() }
    fn isNil(&self) -> bool;
    fn value(&self) -> Option<T>;
    fn error(&self) -> Option<VajramError>;
    fn default(&self, fallback: T) -> T { self.value().unwrap_or(fallback) }
    fn as_errable(&self) -> &Self { self }
}
#[allow(non_snake_case)]
impl<T: Clone> Errable<T> for Result<T, VajramError> {
    fn valuePresent(&self) -> bool { self.is_ok() }
    fn errorPresent(&self) -> bool { self.as_ref().err().map_or(false, |error| !error.is_nil()) }
    fn isNil(&self) -> bool { self.as_ref().err().map_or(false, |error| error.is_nil()) }
    fn value(&self) -> Option<T> { self.as_ref().ok().cloned() }
    fn error(&self) -> Option<VajramError> { self.as_ref().err().cloned() }
}

/// Counts over a fanned-out `T?...` facet (one `Result` per element).
#[allow(non_snake_case)]
pub trait ErrableBatch {
    fn okCount(&self) -> usize;
    fn errorCount(&self) -> usize;
}

impl<T> ErrableBatch for Vec<Result<T, VajramError>> {
    fn okCount(&self) -> usize {
        self.iter().filter(|r| r.is_ok()).count()
    }

    fn errorCount(&self) -> usize {
        self.iter().filter(|r| r.as_ref().err().map_or(false, |e| !e.is_nil())).count()
    }
}
