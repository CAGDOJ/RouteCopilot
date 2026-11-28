package com.routecopilot.spx

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpxVisibleContactParserTest {
    private val header = listOf("Informações do pedido", "BR0000000000X", "Informações do recebedor")
    @Test fun labeledPhone() {
        assertEquals("BR0000000000X" to "5591900000000",
            SpxVisibleContactParser.read(header + "Tel +55 91 90000-0000"))
    }
    @Test fun noPhoneGuessFromAddress() {
        assertNull(SpxVisibleContactParser.read(header + "Endereço 66000000"))
    }
    @Test fun noMaskedNumber() {
        assertNull(SpxVisibleContactParser.read(header + "Tel +55 91 *****-0000"))
    }
    @Test fun noAmbiguousOrder() {
        assertNull(SpxVisibleContactParser.read(header + listOf("BR0000000000Y", "Tel +55 91 90000-0000")))
    }
    @Test fun noListExtraction() {
        assertNull(SpxVisibleContactParser.read(listOf("Em Rota", "BR0000000000X", "Tel +55 91 90000-0000")))
    }
}
