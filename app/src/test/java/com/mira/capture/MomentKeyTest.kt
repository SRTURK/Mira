package com.mira.capture

import org.junit.Assert.*
import org.junit.Test

class MomentKeyTest {
    @Test fun acceptsPlainTextAndBom(){
        assertEquals("test-value",MomentKey.parse("\uFEFFtest-value\r\n".byteInputStream()))
        assertEquals("other",MomentKey.parse("other".byteInputStream()))
    }
    @Test fun rejectsEmptyBinaryAndMultipleKeys(){
        for(s in listOf("", "  ", "a\nb", "a\u0000b", "x".repeat(4097))) {
            assertThrows(IllegalArgumentException::class.java){MomentKey.parse(s.byteInputStream())}
        }
        assertThrows(java.nio.charset.CharacterCodingException::class.java){
            MomentKey.parse(byteArrayOf(0x80.toByte()).inputStream())
        }
    }
    @Test fun pickerHasSevenLocalOptionsAndOneOptionalCloudLook(){
        assertEquals(Look.pickerOrder,Look.visible(true))
        assertEquals(7,Look.visible(false).size)
        assertFalse(Look.visible(false).any{it.moment})
        assertEquals(Look.NONE,Look.visible(false).first())
    }
}
