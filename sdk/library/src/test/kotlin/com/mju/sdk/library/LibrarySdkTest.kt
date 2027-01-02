package com.mju.sdk.library

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySdkTest {

    @Test
    fun parsesTokenAndRecordStatusesWithoutAndroid() {
        val api = ReserveApi()
        val session = api.parseTokenResponse(
            httpCode = 200,
            text = """
                {
                  "access_token": "tok_abc",
                  "refresh_token": "ref_xyz",
                  "user_id": "1001",
                  "real_name": "张三",
                  "account": "3240000001"
                }
            """.trimIndent(),
            fallbackRefresh = ""
        )
        assertNotNull(session)
        assertTrue(session!!.isLoggedIn)
        assertEquals("tok_abc", session.token)
        assertEquals("张三", session.displayName)
        assertEquals("3240000001", session.studentCode)

        val seatRecord = ReserveRecord(
            id = "R1",
            venueName = "图书馆三层",
            roomName = "阅览室A",
            seatName = "018",
            roomType = ReserveRoomType.READING_ROOM.code,
            usingStatus = 0
        )
        assertEquals("待签到", seatRecord.statusLabel)
        assertTrue(seatRecord.canCancel)
        assertEquals("图书馆三层 · 阅览室A · 018", seatRecord.displayTitle)

        val closedRoom = ReserveRoom(id = "M1", status = 1, seatNum = 6)
        assertTrue(closedRoom.isClosed)
        assertEquals(6, closedRoom.maxAttendNum)
        assertFalse(ReserveRoomType.SEMINAR_ROOM.supportsNativeSeatBooking)
    }

    @Test
    fun buildAvailableSeatsPayloadUsesCommaSeparatedStrings() {
        val api = ReserveApi()
        val payload = api.buildAvailableSeatsPayload(
            venueId = "100",
            roomId = " 200 ",
            selectDate = "2026-04-20",
            selectPeriod = "1,2",
            roomType = "1",
            seatIds = listOf(" 501 ", "", "502", "503 ")
        )

        val roomIdsNode = payload["roomIds"]
        val seatIdsNode = payload["seatIds"]
        assertTrue("roomIds must be a JSON string primitive, not an array", roomIdsNode is JsonPrimitive && roomIdsNode.isString)
        assertTrue("seatIds must be a JSON string primitive, not an array", seatIdsNode is JsonPrimitive && seatIdsNode.isString)
        assertFalse(roomIdsNode is JsonArray)
        assertFalse(seatIdsNode is JsonArray)
        assertEquals("200", (roomIdsNode as JsonPrimitive).content)
        assertEquals("501,502,503", (seatIdsNode as JsonPrimitive).content)
        assertEquals("100", (payload["venueId"] as JsonPrimitive).content)
        assertEquals("2026-04-20", (payload["selectDate"] as JsonPrimitive).content)
        assertEquals("1,2", (payload["selectPeriod"] as JsonPrimitive).content)
        assertEquals("1", (payload["roomType"] as JsonPrimitive).content)
    }

    @Test
    fun parseAvailabilityMapHandlesBooleansStringsAndNumericFlags() {
        val api = ReserveApi()
        val root = Json.parseToJsonElement(
            """
            {
              "code": 200,
              "success": true,
              "data": {
                "501": true,
                "502": false,
                "503": "true",
                "504": "false",
                "505": "1",
                "506": "0",
                "507": 1,
                "508": 0,
                "509": null
              }
            }
            """.trimIndent()
        ).jsonObject

        val map = api.parseAvailabilityMap(root)
        assertEquals(true, map["501"])
        assertEquals(false, map["502"])
        assertEquals(true, map["503"])
        assertEquals(false, map["504"])
        assertEquals(true, map["505"])
        assertEquals(false, map["506"])
        assertEquals(true, map["507"])
        assertEquals(false, map["508"])
        assertEquals(false, map["509"])
    }
}
