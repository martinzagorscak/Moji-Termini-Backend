package com.example.mojiterminibe.appointment.exception

import com.example.mojiterminibe.common.error.ApiException
import com.example.mojiterminibe.common.error.ErrorCode

class SlotNotOfferedException(slotId: Long) :
    ApiException(code = ErrorCode.SLOT_NOT_OFFERED, detail = "Slot not offered: $slotId")
