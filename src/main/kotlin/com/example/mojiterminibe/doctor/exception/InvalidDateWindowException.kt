package com.example.mojiterminibe.doctor.exception

import com.example.mojiterminibe.common.error.ApiException
import com.example.mojiterminibe.common.error.ErrorCode

// The message names the broken rule (e.g. "from must not be before today"), so it goes to `detail`.
class InvalidDateWindowException(message: String) :
    ApiException(ErrorCode.VALIDATION_FAILED, message)
