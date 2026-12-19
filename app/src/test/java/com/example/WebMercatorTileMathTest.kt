package com.example

import com.example.data.maps.WebMercatorTileMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class WebMercatorTileMathTest {

    @Test
    fun `latLngToFractionalTile computes exact slippy tile coordinates`() {
        // Equator + Prime Meridian at zoom 1 -> exact center (1.0, 1.0)
        val origin = WebMercatorTileMath.latLngToFractionalTile(0.0, 0.0, zoom = 1)
        assertEquals(1.0, origin.x, 1e-6)
        assertEquals(1.0, origin.y, 1e-6)

        // Real-world coordinate (Lakshmisagar, West Bengal, India) at zoom 17
        val wb = WebMercatorTileMath.latLngToFractionalTile(22.926516, 87.010132, zoom = 17)
        assertEquals(97215, wb.x.toInt())
        assertEquals(56956, wb.y.toInt())
    }

    @Test
    fun `buildTileGridPlan centers target GPS pixel accurately inside crop window`() {
        val lat = 22.926516
        val lng = 87.010132
        val zoom = 17
        val cropW = 310
        val cropH = 310

        val plan = WebMercatorTileMath.buildTileGridPlan(
            latitude = lat,
            longitude = lng,
            zoom = zoom,
            logicalCropWidth = cropW,
            logicalCropHeight = cropH
        )

        assertEquals(cropW, plan.cropWidthPx)
        assertEquals(cropH, plan.cropHeightPx)
        assertTrue(plan.tileCountX in 2..3)
        assertTrue(plan.tileCountY in 2..3)

        val frac = WebMercatorTileMath.latLngToFractionalTile(lat, lng, zoom)
        val expectedLocalX = (frac.x - plan.minTileX) * WebMercatorTileMath.TILE_SIZE_PX
        val expectedLocalY = (frac.y - plan.minTileY) * WebMercatorTileMath.TILE_SIZE_PX
        val cropCenterX = plan.cropLeftPx + plan.cropWidthPx / 2.0
        val cropCenterY = plan.cropTopPx + plan.cropHeightPx / 2.0

        assertTrue("Center X error should be <= 1px", abs(expectedLocalX - cropCenterX) <= 1.0)
        assertTrue("Center Y error should be <= 1px", abs(expectedLocalY - cropCenterY) <= 1.0)
    }

    @Test
    fun `wrapTileX wraps safely across antimeridian and polar latitudes clamp cleanly`() {
        assertEquals(0, WebMercatorTileMath.wrapTileX(16, zoom = 4))
        assertEquals(15, WebMercatorTileMath.wrapTileX(-1, zoom = 4))

        val northPole = WebMercatorTileMath.latLngToFractionalTile(90.0, 180.0, zoom = 16)
        assertTrue(northPole.x.isFinite() && northPole.y.isFinite())

        val southPole = WebMercatorTileMath.latLngToFractionalTile(-90.0, -180.0, zoom = 16)
        assertTrue(southPole.x.isFinite() && southPole.y.isFinite())
    }

    @Test
    fun `worldPxToLatLng round-trips latLngToFractionalTile accurately`() {
        val lat = 22.5726
        val lng = 88.3639
        val zoom = 16
        val frac = WebMercatorTileMath.latLngToFractionalTile(lat, lng, zoom)
        val worldX = frac.x * WebMercatorTileMath.TILE_SIZE_PX
        val worldY = frac.y * WebMercatorTileMath.TILE_SIZE_PX

        val (recoveredLat, recoveredLng) = WebMercatorTileMath.worldPxToLatLng(worldX, worldY, zoom)
        assertEquals(lat, recoveredLat, 1e-5)
        assertEquals(lng, recoveredLng, 1e-5)
    }

    @Test
    fun `shiftLatLngByDrag moves center west and north when dragging right and down`() {
        val startLat = 22.5726
        val startLng = 88.3639
        val zoom = 15

        val (newLat, newLng) = WebMercatorTileMath.shiftLatLngByDrag(
            latitude = startLat,
            longitude = startLng,
            zoom = zoom,
            dragDxPx = 128f,
            dragDyPx = 128f,
            displayedTileSizePx = 256.0
        )

        assertTrue("Dragging map surface right should move center west", newLng < startLng)
        assertTrue("Dragging map surface down should move center north", newLat > startLat)
    }

    @Test
    fun `metersPerTilePixel shrinks by half per zoom level and stays positive`() {
        val resZ14 = WebMercatorTileMath.metersPerTilePixel(22.5726, 14)
        val resZ15 = WebMercatorTileMath.metersPerTilePixel(22.5726, 15)

        assertTrue(resZ14 > 0.0 && resZ15 > 0.0)
        assertEquals(resZ14 / 2.0, resZ15, 1e-6)
    }
}
