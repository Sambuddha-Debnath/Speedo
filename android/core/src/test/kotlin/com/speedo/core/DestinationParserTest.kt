package com.speedo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DestinationParserTest {
    private fun resolved(input: String): Destination =
        (DestinationParser.parse(input) as DestinationRequest.Resolved).destination

    @Test fun plainCoordinates() {
        val d = resolved("12.9716, 77.5946")
        assertEquals(12.9716, d.lat, 1e-9)
        assertEquals(77.5946, d.lon, 1e-9)
    }

    @Test fun outOfRangeIsSearch() {
        assertTrue(DestinationParser.parse("123.4, 77.5") is DestinationRequest.Search)
    }

    @Test fun appleMapsLink() {
        val d = resolved("https://maps.apple.com/?address=Cubbon%20Park,%20Bengaluru&ll=12.9763,77.5929&q=Cubbon%20Park")
        assertEquals(12.9763, d.lat, 1e-9)
        assertEquals("Cubbon Park", d.name)
    }

    @Test fun newAppleMapsPlaceLink() {
        val d = resolved("https://maps.apple.com/place?coordinate=12.9352,77.6245&name=Koramangala")
        assertEquals(77.6245, d.lon, 1e-9)
        assertEquals("Koramangala", d.name)
    }

    @Test fun appleShareTextWithNameLine() {
        val d = resolved("Lalbagh Botanical Garden\nhttps://maps.apple.com/?ll=12.9507,77.5848")
        assertEquals("Lalbagh Botanical Garden", d.name)
    }

    @Test fun appleShortLinkIsFollowed() {
        val r = DestinationParser.parse("https://maps.apple/p/AbCdEf")
        assertTrue(r is DestinationRequest.FollowLink)
    }

    @Test fun appleAddressOnlyIsSearch() {
        val r = DestinationParser.parse("https://maps.apple.com/?daddr=MG+Road+Bengaluru")
        assertEquals(DestinationRequest.Search("MG Road Bengaluru"), r)
    }

    @Test fun googlePlaceLinkPrefersPlacePin() {
        val d = resolved(
            "https://www.google.com/maps/place/Vidhana+Soudha/@12.9790,77.5900,17z/data=!3m1!4b1!4m6!3m5!1s0x0:0x0!8m2!3d12.9796!4d77.5906",
        )
        assertEquals(12.9796, d.lat, 1e-9)
        assertEquals("Vidhana Soudha", d.name)
    }

    @Test fun googleApiLink() {
        val d = resolved("https://www.google.com/maps/dir/?api=1&destination=12.95,77.70")
        assertEquals(77.70, d.lon, 1e-9)
    }

    @Test fun googleSearchText() {
        assertEquals(
            DestinationRequest.Search("Indiranagar 100ft road"),
            DestinationParser.parse("https://www.google.com/maps/search/?api=1&query=Indiranagar+100ft+road"),
        )
    }

    @Test fun googleShortLinkIsFollowed() {
        assertTrue(DestinationParser.parse("https://maps.app.goo.gl/xyz123") is DestinationRequest.FollowLink)
    }

    @Test fun geoUri() {
        val d = resolved("geo:0,0?q=12.97,77.59(Home)")
        assertEquals("Home", d.name)
        assertEquals(12.97, d.lat, 1e-9)
    }

    @Test fun plainTextIsSearch() {
        assertEquals(DestinationRequest.Search("Phoenix Marketcity"), DestinationParser.parse("  Phoenix Marketcity "))
    }

    @Test fun emptyIsNull() {
        assertNull(DestinationParser.parse("   "))
    }

    @Test fun findsCoordinatesInRedirectPage() {
        val d = DestinationParser.findCoordinatesInPage("""<a href="https://maps.apple.com/?ll=12.1,77.2&q=X">""", "X")
        assertEquals(12.1, d!!.lat, 1e-9)
    }
}
