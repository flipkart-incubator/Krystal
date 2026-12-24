mod keka_rt;
pub mod keka_samples;

fn main() {
    let _vajram = std::env::args().nth(1).unwrap_or_else(|| {
        eprintln!("usage: <program> <vajram-name> [--input value]...");
        std::process::exit(2);
    });
    let mut _arguments = std::env::args().skip(2);
    let mut _inputs: std::collections::HashMap<String, Vec<String>> = std::collections::HashMap::new();
    let _arena = crate::keka_rt::Arena::new();
    let _app_context = crate::keka_rt::AppContext::new(std::rc::Rc::new(crate::keka_rt::DefaultInjector::default()));
    while let Some(_flag) = _arguments.next() {
        let _input = _flag.strip_prefix("--").filter(|_input| !_input.is_empty()).unwrap_or_else(|| {
            eprintln!("expected input flag in the form --input value, got {}", _flag);
            std::process::exit(2);
        });
        let _value = _arguments.next().unwrap_or_else(|| {
            eprintln!("missing value for input {}", _input);
            std::process::exit(2);
        });
        _inputs.entry(_input.to_owned()).or_default().push(_value);
    }
    match _vajram.as_str() {
        "a2SqPlusB2Sq" => {
            for _input in _inputs.keys() {
                if !["a", "b"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for a2SqPlusB2Sq", _input);
                    std::process::exit(2);
                }
            }
            let _output = keka_samples::calculator::formulas::a2_sq_plus_b2_sq::call(
                vec![keka_samples::calculator::formulas::a2_sq_plus_b2_sq::A2SqPlusB2SqInputs {
                    a: _arena.alloc(
                        _inputs
                            .get("a")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input a was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input a for a2SqPlusB2Sq");
                                std::process::exit(2)
                            })
                            .parse::<i32>()
                            .unwrap_or_else(|_| {
                                eprintln!("invalid numeric input a for a2SqPlusB2Sq");
                                std::process::exit(2)
                            }),
                    ),
                    b: _arena.alloc(
                        _inputs
                            .get("b")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input b was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input b for a2SqPlusB2Sq");
                                std::process::exit(2)
                            })
                            .parse::<i32>()
                            .unwrap_or_else(|_| {
                                eprintln!("invalid numeric input b for a2SqPlusB2Sq");
                                std::process::exit(2)
                            }),
                    ),
                }],
                &_arena,
                &_app_context,
            )
            .into_iter()
            .next()
            .expect("outside-process Vajram result");
            let _output = match _output {
                Ok(_value) => _value,
                Err(_error) => {
                    eprintln!("error: {}", _error);
                    std::process::exit(1)
                }
            };
            println!("{}", _output);
        }
        "activeWeatherAlerts" => {
            for _input in _inputs.keys() {
                if ![].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for activeWeatherAlerts", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output =
                    keka_samples::weather::weather::active_weather_alerts::call(vec![keka_samples::weather::weather::active_weather_alerts::ActiveWeatherAlertsInputs {}], &_arena, &_app_context)
                        .await
                        .into_iter()
                        .next()
                        .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "activeWeatherAlertsCount" => {
            for _input in _inputs.keys() {
                if ![].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for activeWeatherAlertsCount", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::weather::weather::active_weather_alerts_count::call(
                    vec![keka_samples::weather::weather::active_weather_alerts_count::ActiveWeatherAlertsCountInputs {}],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "add" => {
            for _input in _inputs.keys() {
                if !["a", "b"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for add", _input);
                    std::process::exit(2);
                }
            }
            let _output = keka_samples::calculator::basic_math_ops::add::call(
                vec![keka_samples::calculator::basic_math_ops::add::AddInputs {
                    a: _arena.alloc(
                        _inputs
                            .get("a")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input a was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input a for add");
                                std::process::exit(2)
                            })
                            .parse::<i32>()
                            .unwrap_or_else(|_| {
                                eprintln!("invalid numeric input a for add");
                                std::process::exit(2)
                            }),
                    ),
                    b: _arena.alloc(
                        _inputs
                            .get("b")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input b was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input b for add");
                                std::process::exit(2)
                            })
                            .parse::<i32>()
                            .unwrap_or_else(|_| {
                                eprintln!("invalid numeric input b for add");
                                std::process::exit(2)
                            }),
                    ),
                }],
                &_arena,
                &_app_context,
            )
            .into_iter()
            .next()
            .expect("outside-process Vajram result");
            let _output = match _output {
                Ok(_value) => _value,
                Err(_error) => {
                    eprintln!("error: {}", _error);
                    std::process::exit(1)
                }
            };
            println!("{}", _output);
        }
        "brierScore" => {
            for _input in _inputs.keys() {
                if ![].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for brierScore", _input);
                    std::process::exit(2);
                }
            }
            let _output = keka_samples::math::operators::brier_score::call(vec![keka_samples::math::operators::brier_score::BrierScoreInputs {}], &_arena, &_app_context)
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
            println!("{}", _output);
        }
        "cashAmount" => {
            for _input in _inputs.keys() {
                if !["amount"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for cashAmount", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::unions::unions::cash_amount::call(
                    vec![keka_samples::unions::unions::cash_amount::CashAmountInputs {
                        amount: _arena.alloc(
                            _inputs
                                .get("amount")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input amount was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input amount for cashAmount");
                                    std::process::exit(2)
                                })
                                .parse::<i64>()
                                .unwrap_or_else(|_| {
                                    eprintln!("invalid numeric input amount for cashAmount");
                                    std::process::exit(2)
                                }),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "cashOrDescription" => {
            for _input in _inputs.keys() {
                if !["amount", "kind"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for cashOrDescription", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::unions::unions::cash_or_description::call(
                    vec![keka_samples::unions::unions::cash_or_description::CashOrDescriptionInputs {
                        amount: _arena.alloc(
                            _inputs
                                .get("amount")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input amount was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input amount for cashOrDescription");
                                    std::process::exit(2)
                                })
                                .parse::<i64>()
                                .unwrap_or_else(|_| {
                                    eprintln!("invalid numeric input amount for cashOrDescription");
                                    std::process::exit(2)
                                }),
                        ),
                        kind: _arena.alloc(
                            _inputs
                                .get("kind")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input kind was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input kind for cashOrDescription");
                                    std::process::exit(2)
                                })
                                .to_owned(),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "checkCallPairing" => {
            for _input in _inputs.keys() {
                if !["path"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for checkCallPairing", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::errors::error_handling::check_call_pairing::call(
                    vec![keka_samples::errors::error_handling::check_call_pairing::CheckCallPairingInputs {
                        path: _arena.alloc(
                            _inputs
                                .get("path")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input path was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input path for checkCallPairing");
                                    std::process::exit(2)
                                })
                                .to_owned(),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "checkErrors" => {
            for _input in _inputs.keys() {
                if !["input"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for checkErrors", _input);
                    std::process::exit(2);
                }
            }
            let _output = keka_samples::errors::error_handling::check_errors::call(
                vec![keka_samples::errors::error_handling::check_errors::CheckErrorsInputs {
                    input: _arena.alloc(
                        _inputs
                            .get("input")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input input was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input input for checkErrors");
                                std::process::exit(2)
                            })
                            .to_owned(),
                    ),
                }],
                &_arena,
                &_app_context,
            )
            .into_iter()
            .next()
            .expect("outside-process Vajram result");
            println!("{}", _output);
        }
        "checkErrorsInFanout" => {
            for _input in _inputs.keys() {
                if !["input"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for checkErrorsInFanout", _input);
                    std::process::exit(2);
                }
            }
            let _output = keka_samples::errors::error_handling::check_errors_in_fanout::call(
                vec![keka_samples::errors::error_handling::check_errors_in_fanout::CheckErrorsInFanoutInputs {
                    input: _arena.alloc(
                        _inputs
                            .get("input")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input input was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input input for checkErrorsInFanout");
                                std::process::exit(2)
                            })
                            .to_owned(),
                    ),
                }],
                &_arena,
                &_app_context,
            )
            .into_iter()
            .next()
            .expect("outside-process Vajram result");
            println!("{}", _output);
        }
        "checkNoErrorsInFanout" => {
            for _input in _inputs.keys() {
                if !["input"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for checkNoErrorsInFanout", _input);
                    std::process::exit(2);
                }
            }
            let _output = keka_samples::errors::error_handling::check_no_errors_in_fanout::call(
                vec![keka_samples::errors::error_handling::check_no_errors_in_fanout::CheckNoErrorsInFanoutInputs {
                    input: _arena.alloc(
                        _inputs
                            .get("input")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input input was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input input for checkNoErrorsInFanout");
                                std::process::exit(2)
                            })
                            .to_owned(),
                    ),
                }],
                &_arena,
                &_app_context,
            )
            .into_iter()
            .next()
            .expect("outside-process Vajram result");
            println!("{}", _output);
        }
        "checkPartialFailure" => {
            for _input in _inputs.keys() {
                if !["path"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for checkPartialFailure", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::errors::error_handling::check_partial_failure::call(
                    vec![keka_samples::errors::error_handling::check_partial_failure::CheckPartialFailureInputs {
                        path: _arena.alloc(
                            _inputs
                                .get("path")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input path was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input path for checkPartialFailure");
                                    std::process::exit(2)
                                })
                                .to_owned(),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "checkRating" => {
            for _input in _inputs.keys() {
                if !["rating"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for checkRating", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::unions::unions::check_rating::call(
                    vec![keka_samples::unions::unions::check_rating::CheckRatingInputs {
                        rating: _arena.alloc(
                            _inputs
                                .get("rating")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input rating was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input rating for checkRating");
                                    std::process::exit(2)
                                })
                                .parse::<i64>()
                                .unwrap_or_else(|_| {
                                    eprintln!("invalid numeric input rating for checkRating");
                                    std::process::exit(2)
                                }),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "checkSingleCall" => {
            for _input in _inputs.keys() {
                if !["input"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for checkSingleCall", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::errors::error_handling::check_single_call::call(
                    vec![keka_samples::errors::error_handling::check_single_call::CheckSingleCallInputs {
                        input: _arena.alloc(
                            _inputs
                                .get("input")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input input was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input input for checkSingleCall");
                                    std::process::exit(2)
                                })
                                .to_owned(),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "checkedSetting" => {
            for _input in _inputs.keys() {
                if !["key"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for checkedSetting", _input);
                    std::process::exit(2);
                }
            }
            let _output = keka_samples::errors::error_handling::checked_setting::call(
                vec![keka_samples::errors::error_handling::checked_setting::CheckedSettingInputs {
                    key: _arena.alloc(
                        _inputs
                            .get("key")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input key was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input key for checkedSetting");
                                std::process::exit(2)
                            })
                            .to_owned(),
                    ),
                }],
                &_arena,
                &_app_context,
            )
            .into_iter()
            .next()
            .expect("outside-process Vajram result");
            let _output = match _output {
                Ok(_value) => _value,
                Err(_error) => {
                    eprintln!("error: {}", _error);
                    std::process::exit(1)
                }
            };
            println!("{}", _output);
        }
        "circleWeight" => {
            for _input in _inputs.keys() {
                if !["trustProduct"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for circleWeight", _input);
                    std::process::exit(2);
                }
            }
            let _output = keka_samples::math::operators::circle_weight::call(
                vec![keka_samples::math::operators::circle_weight::CircleWeightInputs {
                    trustProduct: _arena.alloc(
                        _inputs
                            .get("trustProduct")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input trustProduct was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input trustProduct for circleWeight");
                                std::process::exit(2)
                            })
                            .parse::<f64>()
                            .unwrap_or_else(|_| {
                                eprintln!("invalid numeric input trustProduct for circleWeight");
                                std::process::exit(2)
                            }),
                    ),
                }],
                &_arena,
                &_app_context,
            )
            .into_iter()
            .next()
            .expect("outside-process Vajram result");
            println!("{}", _output);
        }
        "clampedIsValid" => {
            for _input in _inputs.keys() {
                if !["rating"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for clampedIsValid", _input);
                    std::process::exit(2);
                }
            }
            let _output = keka_samples::math::operators::clamped_is_valid::call(
                vec![keka_samples::math::operators::clamped_is_valid::ClampedIsValidInputs {
                    rating: _arena.alloc(
                        _inputs
                            .get("rating")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input rating was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input rating for clampedIsValid");
                                std::process::exit(2)
                            })
                            .parse::<i64>()
                            .unwrap_or_else(|_| {
                                eprintln!("invalid numeric input rating for clampedIsValid");
                                std::process::exit(2)
                            }),
                    ),
                }],
                &_arena,
                &_app_context,
            )
            .into_iter()
            .next()
            .expect("outside-process Vajram result");
            println!("{}", _output);
        }
        "describeAccount" => {
            for _input in _inputs.keys() {
                if !["id"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for describeAccount", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::models::accounts::describe_account::call(
                    vec![keka_samples::models::accounts::describe_account::DescribeAccountInputs {
                        id: _arena.alloc(
                            _inputs
                                .get("id")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input id was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input id for describeAccount");
                                    std::process::exit(2)
                                })
                                .to_owned(),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "describeSetting" => {
            for _input in _inputs.keys() {
                if !["key"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for describeSetting", _input);
                    std::process::exit(2);
                }
            }
            let _output = keka_samples::errors::error_handling::describe_setting::call(
                vec![keka_samples::errors::error_handling::describe_setting::DescribeSettingInputs {
                    key: _arena.alloc(
                        _inputs
                            .get("key")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input key was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input key for describeSetting");
                                std::process::exit(2)
                            })
                            .to_owned(),
                    ),
                }],
                &_arena,
                &_app_context,
            )
            .into_iter()
            .next()
            .expect("outside-process Vajram result");
            println!("{}", _output);
        }
        "differentMoney" => {
            for _input in _inputs.keys() {
                if !["amountMinor"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for differentMoney", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::models::accounts::different_money::call(
                    vec![keka_samples::models::accounts::different_money::DifferentMoneyInputs {
                        amountMinor: _arena.alloc(
                            _inputs
                                .get("amountMinor")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input amountMinor was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input amountMinor for differentMoney");
                                    std::process::exit(2)
                                })
                                .parse::<i64>()
                                .unwrap_or_else(|_| {
                                    eprintln!("invalid numeric input amountMinor for differentMoney");
                                    std::process::exit(2)
                                }),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "differs" => {
            for _input in _inputs.keys() {
                if !["a", "b"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for differs", _input);
                    std::process::exit(2);
                }
            }
            let _output = keka_samples::math::operators::differs::call(
                vec![keka_samples::math::operators::differs::DiffersInputs {
                    a: _arena.alloc(
                        _inputs
                            .get("a")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input a was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input a for differs");
                                std::process::exit(2)
                            })
                            .parse::<i64>()
                            .unwrap_or_else(|_| {
                                eprintln!("invalid numeric input a for differs");
                                std::process::exit(2)
                            }),
                    ),
                    b: _arena.alloc(
                        _inputs
                            .get("b")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input b was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input b for differs");
                                std::process::exit(2)
                            })
                            .parse::<i64>()
                            .unwrap_or_else(|_| {
                                eprintln!("invalid numeric input b for differs");
                                std::process::exit(2)
                            }),
                    ),
                }],
                &_arena,
                &_app_context,
            )
            .into_iter()
            .next()
            .expect("outside-process Vajram result");
            println!("{}", _output);
        }
        "floatSameness" => {
            for _input in _inputs.keys() {
                if !["zero"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for floatSameness", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::models::accounts::float_sameness::call(
                    vec![keka_samples::models::accounts::float_sameness::FloatSamenessInputs {
                        zero: _arena.alloc(
                            _inputs
                                .get("zero")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input zero was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input zero for floatSameness");
                                    std::process::exit(2)
                                })
                                .parse::<f64>()
                                .unwrap_or_else(|_| {
                                    eprintln!("invalid numeric input zero for floatSameness");
                                    std::process::exit(2)
                                }),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "headFile" => {
            for _input in _inputs.keys() {
                if !["numChars", "filePath"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for headFile", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::hello::head_file::head_file::call(
                    vec![keka_samples::hello::head_file::head_file::HeadFileInputs {
                        numChars: _arena.alloc(
                            _inputs
                                .get("numChars")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input numChars was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input numChars for headFile");
                                    std::process::exit(2)
                                })
                                .parse::<i32>()
                                .unwrap_or_else(|_| {
                                    eprintln!("invalid numeric input numChars for headFile");
                                    std::process::exit(2)
                                }),
                        ),
                        filePath: _arena.alloc(
                            _inputs
                                .get("filePath")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input filePath was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input filePath for headFile");
                                    std::process::exit(2)
                                })
                                .to_owned(),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "helloWorld" => {
            for _input in _inputs.keys() {
                if ![].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for helloWorld", _input);
                    std::process::exit(2);
                }
            }
            let _output = keka_samples::hello::hello_world::hello_world::call(vec![keka_samples::hello::hello_world::hello_world::HelloWorldInputs {}], &_arena, &_app_context)
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
            let _ = _output;
        }
        "helloWorld2" => {
            for _input in _inputs.keys() {
                if !["name"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for helloWorld2", _input);
                    std::process::exit(2);
                }
            }
            let _output = keka_samples::hello::hello_world2::hello_world2::call(
                vec![keka_samples::hello::hello_world2::hello_world2::HelloWorld2Inputs {
                    name: _arena.alloc(
                        _inputs
                            .get("name")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input name was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input name for helloWorld2");
                                std::process::exit(2)
                            })
                            .to_owned(),
                    ),
                }],
                &_arena,
                &_app_context,
            )
            .into_iter()
            .next()
            .expect("outside-process Vajram result");
            println!("{}", _output);
        }
        "isPublic" => {
            for _input in _inputs.keys() {
                if !["name"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for isPublic", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::unions::unions::is_public::call(
                    vec![keka_samples::unions::unions::is_public::IsPublicInputs {
                        name: _arena.alloc(
                            _inputs
                                .get("name")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input name was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input name for isPublic");
                                    std::process::exit(2)
                                })
                                .to_owned(),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "isValidConfidence" => {
            for _input in _inputs.keys() {
                if !["confidence"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for isValidConfidence", _input);
                    std::process::exit(2);
                }
            }
            let _output = keka_samples::math::operators::is_valid_confidence::call(
                vec![keka_samples::math::operators::is_valid_confidence::IsValidConfidenceInputs {
                    confidence: _arena.alloc(
                        _inputs
                            .get("confidence")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input confidence was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input confidence for isValidConfidence");
                                std::process::exit(2)
                            })
                            .parse::<i64>()
                            .unwrap_or_else(|_| {
                                eprintln!("invalid numeric input confidence for isValidConfidence");
                                std::process::exit(2)
                            }),
                    ),
                }],
                &_arena,
                &_app_context,
            )
            .into_iter()
            .next()
            .expect("outside-process Vajram result");
            println!("{}", _output);
        }
        "kindsOfTxn" => {
            for _input in _inputs.keys() {
                if !["amount"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for kindsOfTxn", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::unions::unions::kinds_of_txn::call(
                    vec![keka_samples::unions::unions::kinds_of_txn::KindsOfTxnInputs {
                        amount: _arena.alloc(
                            _inputs
                                .get("amount")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input amount was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input amount for kindsOfTxn");
                                    std::process::exit(2)
                                })
                                .parse::<i64>()
                                .unwrap_or_else(|_| {
                                    eprintln!("invalid numeric input amount for kindsOfTxn");
                                    std::process::exit(2)
                                }),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "multiHeadFiles" => {
            for _input in _inputs.keys() {
                if !["separator", "filePath"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for multiHeadFiles", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::hello::multi_head_files::multi_head_files::call(
                    vec![keka_samples::hello::multi_head_files::multi_head_files::MultiHeadFilesInputs {
                        separator: _arena.alloc(
                            _inputs
                                .get("separator")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input separator was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input separator for multiHeadFiles");
                                    std::process::exit(2)
                                })
                                .to_owned(),
                        ),
                        filePath: _arena.alloc(
                            _inputs
                                .get("filePath")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input filePath was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input filePath for multiHeadFiles");
                                    std::process::exit(2)
                                })
                                .to_owned(),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "multiply" => {
            for _input in _inputs.keys() {
                if !["a", "b"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for multiply", _input);
                    std::process::exit(2);
                }
            }
            let _output = keka_samples::calculator::basic_math_ops::multiply::call(
                vec![keka_samples::calculator::basic_math_ops::multiply::MultiplyInputs {
                    a: _arena.alloc(
                        _inputs
                            .get("a")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input a was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input a for multiply");
                                std::process::exit(2)
                            })
                            .parse::<i32>()
                            .unwrap_or_else(|_| {
                                eprintln!("invalid numeric input a for multiply");
                                std::process::exit(2)
                            }),
                    ),
                    b: _arena.alloc(
                        _inputs
                            .get("b")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input b was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input b for multiply");
                                std::process::exit(2)
                            })
                            .parse::<i32>()
                            .unwrap_or_else(|_| {
                                eprintln!("invalid numeric input b for multiply");
                                std::process::exit(2)
                            }),
                    ),
                }],
                &_arena,
                &_app_context,
            )
            .into_iter()
            .next()
            .expect("outside-process Vajram result");
            let _output = match _output {
                Ok(_value) => _value,
                Err(_error) => {
                    eprintln!("error: {}", _error);
                    std::process::exit(1)
                }
            };
            println!("{}", _output);
        }
        "nicknameIsNil" => {
            for _input in _inputs.keys() {
                if !["id"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for nicknameIsNil", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::models::accounts::nickname_is_nil::call(
                    vec![keka_samples::models::accounts::nickname_is_nil::NicknameIsNilInputs {
                        id: _arena.alloc(
                            _inputs
                                .get("id")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input id was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input id for nicknameIsNil");
                                    std::process::exit(2)
                                })
                                .to_owned(),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "nicknameIsSet" => {
            for _input in _inputs.keys() {
                if !["id"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for nicknameIsSet", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::models::accounts::nickname_is_set::call(
                    vec![keka_samples::models::accounts::nickname_is_set::NicknameIsSetInputs {
                        id: _arena.alloc(
                            _inputs
                                .get("id")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input id was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input id for nicknameIsSet");
                                    std::process::exit(2)
                                })
                                .to_owned(),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "nonEmptySetting" => {
            for _input in _inputs.keys() {
                if !["key"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for nonEmptySetting", _input);
                    std::process::exit(2);
                }
            }
            let _output = keka_samples::errors::error_handling::non_empty_setting::call(
                vec![keka_samples::errors::error_handling::non_empty_setting::NonEmptySettingInputs {
                    key: _arena.alloc(
                        _inputs
                            .get("key")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input key was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input key for nonEmptySetting");
                                std::process::exit(2)
                            })
                            .to_owned(),
                    ),
                }],
                &_arena,
                &_app_context,
            )
            .into_iter()
            .next()
            .expect("outside-process Vajram result");
            let _output = match _output {
                Ok(_value) => _value,
                Err(_error) => {
                    eprintln!("error: {}", _error);
                    std::process::exit(1)
                }
            };
            println!("{}", _output);
        }
        "notCash" => {
            for _input in _inputs.keys() {
                if !["number"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for notCash", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::unions::unions::not_cash::call(
                    vec![keka_samples::unions::unions::not_cash::NotCashInputs {
                        number: _arena.alloc(
                            _inputs
                                .get("number")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input number was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input number for notCash");
                                    std::process::exit(2)
                                })
                                .to_owned(),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "payByCard" => {
            for _input in _inputs.keys() {
                if !["number"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for payByCard", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::unions::unions::pay_by_card::call(
                    vec![keka_samples::unions::unions::pay_by_card::PayByCardInputs {
                        number: _arena.alloc(
                            _inputs
                                .get("number")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input number was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input number for payByCard");
                                    std::process::exit(2)
                                })
                                .to_owned(),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "readAvailable" => {
            for _input in _inputs.keys() {
                if !["path"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for readAvailable", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::errors::error_handling::read_available::call(
                    vec![keka_samples::errors::error_handling::read_available::ReadAvailableInputs {
                        path: _arena.alloc(
                            _inputs
                                .get("path")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input path was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input path for readAvailable");
                                    std::process::exit(2)
                                })
                                .to_owned(),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "rectArea" => {
            for _input in _inputs.keys() {
                if !["width", "height"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for rectArea", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::unions::unions::rect_area::call(
                    vec![keka_samples::unions::unions::rect_area::RectAreaInputs {
                        width: _arena.alloc(
                            _inputs
                                .get("width")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input width was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input width for rectArea");
                                    std::process::exit(2)
                                })
                                .parse::<f64>()
                                .unwrap_or_else(|_| {
                                    eprintln!("invalid numeric input width for rectArea");
                                    std::process::exit(2)
                                }),
                        ),
                        height: _arena.alloc(
                            _inputs
                                .get("height")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input height was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input height for rectArea");
                                    std::process::exit(2)
                                })
                                .parse::<f64>()
                                .unwrap_or_else(|_| {
                                    eprintln!("invalid numeric input height for rectArea");
                                    std::process::exit(2)
                                }),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "safeRatio" => {
            for _input in _inputs.keys() {
                if !["total", "count"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for safeRatio", _input);
                    std::process::exit(2);
                }
            }
            let _output = keka_samples::math::operators::safe_ratio::call(
                vec![keka_samples::math::operators::safe_ratio::SafeRatioInputs {
                    total: _arena.alloc(
                        _inputs
                            .get("total")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input total was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input total for safeRatio");
                                std::process::exit(2)
                            })
                            .parse::<i64>()
                            .unwrap_or_else(|_| {
                                eprintln!("invalid numeric input total for safeRatio");
                                std::process::exit(2)
                            }),
                    ),
                    count: _arena.alloc(
                        _inputs
                            .get("count")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input count was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input count for safeRatio");
                                std::process::exit(2)
                            })
                            .parse::<i64>()
                            .unwrap_or_else(|_| {
                                eprintln!("invalid numeric input count for safeRatio");
                                std::process::exit(2)
                            }),
                    ),
                }],
                &_arena,
                &_app_context,
            )
            .into_iter()
            .next()
            .expect("outside-process Vajram result");
            println!("{}", _output);
        }
        "sameAccount" => {
            for _input in _inputs.keys() {
                if !["id"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for sameAccount", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::models::accounts::same_account::call(
                    vec![keka_samples::models::accounts::same_account::SameAccountInputs {
                        id: _arena.alloc(
                            _inputs
                                .get("id")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input id was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input id for sameAccount");
                                    std::process::exit(2)
                                })
                                .to_owned(),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "sameMoney" => {
            for _input in _inputs.keys() {
                if !["amountMinor"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for sameMoney", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::models::accounts::same_money::call(
                    vec![keka_samples::models::accounts::same_money::SameMoneyInputs {
                        amountMinor: _arena.alloc(
                            _inputs
                                .get("amountMinor")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input amountMinor was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input amountMinor for sameMoney");
                                    std::process::exit(2)
                                })
                                .parse::<i64>()
                                .unwrap_or_else(|_| {
                                    eprintln!("invalid numeric input amountMinor for sameMoney");
                                    std::process::exit(2)
                                }),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "sameSession" => {
            for _input in _inputs.keys() {
                if !["user"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for sameSession", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::ledger::ledger::same_session::call(
                    vec![keka_samples::ledger::ledger::same_session::SameSessionInputs {
                        user: _arena.alloc(
                            _inputs
                                .get("user")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input user was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input user for sameSession");
                                    std::process::exit(2)
                                })
                                .to_owned(),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "sayHelloToFriends" => {
            for _input in _inputs.keys() {
                if !["userId"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for sayHelloToFriends", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::friends::say_hello_to_friends::say_hello_to_friends::call(
                    vec![keka_samples::friends::say_hello_to_friends::say_hello_to_friends::SayHelloToFriendsInputs {
                        userId: _arena.alloc(
                            _inputs
                                .get("userId")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input userId was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input userId for sayHelloToFriends");
                                    std::process::exit(2)
                                })
                                .to_owned(),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "scaledWeight" => {
            for _input in _inputs.keys() {
                if !["trust", "scale"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for scaledWeight", _input);
                    std::process::exit(2);
                }
            }
            let _output = keka_samples::math::operators::scaled_weight::call(
                vec![keka_samples::math::operators::scaled_weight::ScaledWeightInputs {
                    trust: _arena.alloc(
                        _inputs
                            .get("trust")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input trust was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input trust for scaledWeight");
                                std::process::exit(2)
                            })
                            .parse::<i64>()
                            .unwrap_or_else(|_| {
                                eprintln!("invalid numeric input trust for scaledWeight");
                                std::process::exit(2)
                            }),
                    ),
                    scale: _arena.alloc(
                        _inputs
                            .get("scale")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input scale was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input scale for scaledWeight");
                                std::process::exit(2)
                            })
                            .parse::<i64>()
                            .unwrap_or_else(|_| {
                                eprintln!("invalid numeric input scale for scaledWeight");
                                std::process::exit(2)
                            }),
                    ),
                }],
                &_arena,
                &_app_context,
            )
            .into_iter()
            .next()
            .expect("outside-process Vajram result");
            let _output = match _output {
                Ok(_value) => _value,
                Err(_error) => {
                    eprintln!("error: {}", _error);
                    std::process::exit(1)
                }
            };
            println!("{}", _output);
        }
        "settingErrorKind" => {
            for _input in _inputs.keys() {
                if !["key"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for settingErrorKind", _input);
                    std::process::exit(2);
                }
            }
            let _output = keka_samples::errors::error_handling::setting_error_kind::call(
                vec![keka_samples::errors::error_handling::setting_error_kind::SettingErrorKindInputs {
                    key: _arena.alloc(
                        _inputs
                            .get("key")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input key was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input key for settingErrorKind");
                                std::process::exit(2)
                            })
                            .to_owned(),
                    ),
                }],
                &_arena,
                &_app_context,
            )
            .into_iter()
            .next()
            .expect("outside-process Vajram result");
            println!("{}", _output);
        }
        "settingIsForbidden" => {
            for _input in _inputs.keys() {
                if !["key"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for settingIsForbidden", _input);
                    std::process::exit(2);
                }
            }
            let _output = keka_samples::errors::error_handling::setting_is_forbidden::call(
                vec![keka_samples::errors::error_handling::setting_is_forbidden::SettingIsForbiddenInputs {
                    key: _arena.alloc(
                        _inputs
                            .get("key")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input key was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input key for settingIsForbidden");
                                std::process::exit(2)
                            })
                            .to_owned(),
                    ),
                }],
                &_arena,
                &_app_context,
            )
            .into_iter()
            .next()
            .expect("outside-process Vajram result");
            println!("{}", _output);
        }
        "settingOrDefault" => {
            for _input in _inputs.keys() {
                if !["key"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for settingOrDefault", _input);
                    std::process::exit(2);
                }
            }
            let _output = keka_samples::errors::error_handling::setting_or_default::call(
                vec![keka_samples::errors::error_handling::setting_or_default::SettingOrDefaultInputs {
                    key: _arena.alloc(
                        _inputs
                            .get("key")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input key was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input key for settingOrDefault");
                                std::process::exit(2)
                            })
                            .to_owned(),
                    ),
                }],
                &_arena,
                &_app_context,
            )
            .into_iter()
            .next()
            .expect("outside-process Vajram result");
            let _output = match _output {
                Ok(_value) => _value,
                Err(_error) => {
                    eprintln!("error: {}", _error);
                    std::process::exit(1)
                }
            };
            println!("{}", _output);
        }
        "settingOrFail" => {
            for _input in _inputs.keys() {
                if !["key"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for settingOrFail", _input);
                    std::process::exit(2);
                }
            }
            let _output = keka_samples::errors::error_handling::setting_or_fail::call(
                vec![keka_samples::errors::error_handling::setting_or_fail::SettingOrFailInputs {
                    key: _arena.alloc(
                        _inputs
                            .get("key")
                            .map(|_values| {
                                if _values.len() > 1 {
                                    eprintln!("input key was specified more than once");
                                    std::process::exit(2)
                                }
                                &_values[0]
                            })
                            .unwrap_or_else(|| {
                                eprintln!("missing input key for settingOrFail");
                                std::process::exit(2)
                            })
                            .to_owned(),
                    ),
                }],
                &_arena,
                &_app_context,
            )
            .into_iter()
            .next()
            .expect("outside-process Vajram result");
            let _output = match _output {
                Ok(_value) => _value,
                Err(_error) => {
                    eprintln!("error: {}", _error);
                    std::process::exit(1)
                }
            };
            println!("{}", _output);
        }
        "transfer" => {
            for _input in _inputs.keys() {
                if !["account"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for transfer", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::ledger::ledger::transfer::call(
                    vec![keka_samples::ledger::ledger::transfer::TransferInputs {
                        account: _arena.alloc(
                            _inputs
                                .get("account")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input account was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input account for transfer");
                                    std::process::exit(2)
                                })
                                .to_owned(),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "trustLabel" => {
            for _input in _inputs.keys() {
                if !["score"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for trustLabel", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::unions::unions::trust_label::call(
                    vec![keka_samples::unions::unions::trust_label::TrustLabelInputs {
                        score: _arena.alloc(
                            _inputs
                                .get("score")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input score was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input score for trustLabel");
                                    std::process::exit(2)
                                })
                                .parse::<i64>()
                                .unwrap_or_else(|_| {
                                    eprintln!("invalid numeric input score for trustLabel");
                                    std::process::exit(2)
                                }),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        "twoHeadFiles" => {
            for _input in _inputs.keys() {
                if !["separator", "filePath1", "filePath2"].contains(&_input.as_str()) {
                    eprintln!("unknown input {} for twoHeadFiles", _input);
                    std::process::exit(2);
                }
            }
            let _runtime = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
            let _local = tokio::task::LocalSet::new();
            _local.block_on(&_runtime, async {
                let _output = keka_samples::hello::multi_head_files::two_head_files::call(
                    vec![keka_samples::hello::multi_head_files::two_head_files::TwoHeadFilesInputs {
                        separator: _arena.alloc(
                            _inputs
                                .get("separator")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input separator was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input separator for twoHeadFiles");
                                    std::process::exit(2)
                                })
                                .to_owned(),
                        ),
                        filePath1: _arena.alloc(
                            _inputs
                                .get("filePath1")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input filePath1 was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input filePath1 for twoHeadFiles");
                                    std::process::exit(2)
                                })
                                .to_owned(),
                        ),
                        filePath2: _arena.alloc(
                            _inputs
                                .get("filePath2")
                                .map(|_values| {
                                    if _values.len() > 1 {
                                        eprintln!("input filePath2 was specified more than once");
                                        std::process::exit(2)
                                    }
                                    &_values[0]
                                })
                                .unwrap_or_else(|| {
                                    eprintln!("missing input filePath2 for twoHeadFiles");
                                    std::process::exit(2)
                                })
                                .to_owned(),
                        ),
                    }],
                    &_arena,
                    &_app_context,
                )
                .await
                .into_iter()
                .next()
                .expect("outside-process Vajram result");
                let _output = match _output {
                    Ok(_value) => _value,
                    Err(_error) => {
                        eprintln!("error: {}", _error);
                        std::process::exit(1)
                    }
                };
                println!("{}", _output);
            });
        }
        _ => {
            eprintln!("Vajram {} has not been declared to be called from outside-process", _vajram);
            std::process::exit(2);
        }
    }
}
