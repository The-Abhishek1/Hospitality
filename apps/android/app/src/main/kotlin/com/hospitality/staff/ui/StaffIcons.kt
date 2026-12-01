package com.hospitality.staff.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

// Small, consistent vector set; avoid shipping thousands of unused icon classes.
private fun icon(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
    pathData = PathParser().parsePathString(path).toNodes(), fill = null, stroke = SolidColor(Color.Black),
    strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round
).build()
object StaffIcons {
    val Today = icon("Today", "M5,4H19Q21,4 21,6V20H3V6Q3,4 5,4M7,2V6M17,2V6M3,9H21M7,13H10V16H7Z")
    val DateRange = icon("Dates", "M5,4H19Q21,4 21,6V20H3V6Q3,4 5,4M7,2V6M17,2V6M3,9H21M7,13H9M14,13H16M7,17H9M14,17H16")
    val PeopleAlt = icon("Guests", "M9,4A3,3 0,1 1,9 10A3,3 0,1 1,9 4M3,20V17Q3,13 9,13Q15,13 15,17V20M16,4Q22,7 16,10M18,14Q22,14 22,18V20")
    val TaskAlt = icon("Tasks", "M20,11V19Q20,21 18,21H5Q3,21 3,19V6Q3,4 5,4H13M8,11L12,15L21,4")
    val Bed = icon("Rooms", "M3,5V21M21,10V21M3,17H21M3,10H10V17M10,10H18Q21,10 21,13M5,8H8")
    val RoomService = icon("Services", "M3,18H21M5,16A7,7 0,0 1,19 16M12,6V9M10,5H14")
    val Restaurant = icon("Kitchen", "M5,3V8Q5,11 8,11Q11,11 11,8V3M8,3V21M20,3Q15,8 17,12H20M20,3V21")
    val AccountBalanceWallet = icon("Billing", "M19,7V4H5Q3,4 3,7V19Q3,21 5,21H21V7H5M21,11H16V16H21M18,13.5H18.1")
    val ChatBubbleOutline = icon("Inbox", "M5,3H19Q21,3 21,5V16Q21,18 19,18H8L3,22V5Q3,3 5,3M7,8H17M7,12H14")
    val MoreHoriz = icon("More", "M5,12H5.1M12,12H12.1M19,12H19.1")
    val ArrowBack = icon("Back", "M20,12H4M10,5L3,12L10,19")
    val Check = icon("Selected", "M4,12L9,17L21,5")
    val ChevronRight = icon("Open", "M9,5L16,12L9,19")
    val ExpandMore = icon("Change hotel", "M6,9L12,15L18,9")
    val Logout = icon("Sign out", "M10,3H4V21H10M9,12H22M17,7L22,12L17,17")
    val Refresh = icon("Refresh", "M20,10A8,8 0,1 0,19 17M20,4V10H14")
    val Search = icon("Search", "M10,3A7,7 0,1 1,10 17A7,7 0,1 1,10 3M15,15L22,22")
    val Visibility = icon("Show password", "M2,12Q12,-1 22,12Q12,25 2,12M12,8A4,4 0,1 1,12 16A4,4 0,1 1,12 8")
    val VisibilityOff = icon("Hide password", "M3,3L21,21M2,12Q6,7 9,7M13,5Q18,6 22,12Q20,15 17,17M13,19Q6,19 2,12")
}
