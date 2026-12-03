package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.ui.PageInfo
import com.luminesway.infinityclinic.ui.pageInfo
import kotlin.test.Test
import kotlin.test.assertEquals

class PaginationTest {
    @Test
    fun splitsIntoPagesAndClamps() {
        assertEquals(PageInfo(page = 0, pageCount = 3, from = 0, to = 5), pageInfo(12, 0, 5))
        assertEquals(PageInfo(page = 2, pageCount = 3, from = 10, to = 12), pageInfo(12, 2, 5)) // short last page
        assertEquals(PageInfo(page = 2, pageCount = 3, from = 10, to = 12), pageInfo(12, 9, 5)) // past the end
        assertEquals(PageInfo(page = 0, pageCount = 3, from = 0, to = 5), pageInfo(12, -1, 5))
        assertEquals(PageInfo(page = 0, pageCount = 1, from = 0, to = 0), pageInfo(0, 0, 5))     // empty list
    }
}

class PageInputTest {
    @Test
    fun typedPageIsClampedToTheHighestPage() {
        assertEquals(1, com.luminesway.infinityclinic.ui.pageFromInput("2", 3))
        assertEquals(2, com.luminesway.infinityclinic.ui.pageFromInput("3", 3))
        assertEquals(2, com.luminesway.infinityclinic.ui.pageFromInput("99", 3))          // doesn't exist -> last
        assertEquals(2, com.luminesway.infinityclinic.ui.pageFromInput("99999999999", 3)) // overflows Int -> last
        assertEquals(0, com.luminesway.infinityclinic.ui.pageFromInput("0", 3))
        assertEquals(null, com.luminesway.infinityclinic.ui.pageFromInput("", 3))
        assertEquals(null, com.luminesway.infinityclinic.ui.pageFromInput("abc", 3))
    }
}
