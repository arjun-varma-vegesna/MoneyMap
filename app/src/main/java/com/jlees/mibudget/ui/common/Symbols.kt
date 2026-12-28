// Material Symbols Rounded (google/material-design-icons, Apache 2.0): every symbol mi. Budget draws, each a vector
// drawable res/drawable/sym_<name>.xml (24dp, viewport 960, white fill, tinted when drawn). mi. apps use only Material
// Symbols Rounded. Add one from "symbols/android/<name>/materialsymbolsrounded/<name>_24px.xml" and list it here.
package com.jlees.mibudget.ui.common

import android.content.res.Resources
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import com.jlees.mibudget.R

/**
 * The app's resources, set first thing in MiApp.onCreate (before any screen, widget or job starts), so a symbol can be
 * named anywhere: in a composable, or in a plain list like a settings section. Each loads once, when first used.
 */
lateinit var symbolResources: Resources

private fun sym(id: Int): ImageVector = ImageVector.vectorResource(null, symbolResources, id)

/** Material Symbols Rounded, by name (Sym.Delete is the "delete" symbol, R.drawable.sym_delete). */
object Sym {
    val AccountBalance: ImageVector by lazy { sym(R.drawable.sym_account_balance) }
    val AccountBalanceWallet: ImageVector by lazy { sym(R.drawable.sym_account_balance_wallet) }
    val Add: ImageVector by lazy { sym(R.drawable.sym_add) }
    val AddAPhoto: ImageVector by lazy { sym(R.drawable.sym_add_a_photo) }
    val AddPhotoAlternate: ImageVector by lazy { sym(R.drawable.sym_add_photo_alternate) }
    val Apps: ImageVector by lazy { sym(R.drawable.sym_apps) }
    val ArrowBack: ImageVector by lazy { sym(R.drawable.sym_arrow_back) }
    val ArrowDropDown: ImageVector by lazy { sym(R.drawable.sym_arrow_drop_down) }
    val ArrowForward: ImageVector by lazy { sym(R.drawable.sym_arrow_forward) }
    val ArrowUpward: ImageVector by lazy { sym(R.drawable.sym_arrow_upward) }
    val AutoAwesome: ImageVector by lazy { sym(R.drawable.sym_auto_awesome) }
    val Autorenew: ImageVector by lazy { sym(R.drawable.sym_autorenew) }
    val AutoStories: ImageVector by lazy { sym(R.drawable.sym_auto_stories) }
    val BarChart: ImageVector by lazy { sym(R.drawable.sym_bar_chart) }
    val BatteryChargingFull: ImageVector by lazy { sym(R.drawable.sym_battery_charging_full) }
    val BeachAccess: ImageVector by lazy { sym(R.drawable.sym_beach_access) }
    val Bolt: ImageVector by lazy { sym(R.drawable.sym_bolt) }
    val Brush: ImageVector by lazy { sym(R.drawable.sym_brush) }
    val BugReport: ImageVector by lazy { sym(R.drawable.sym_bug_report) }
    val Build: ImageVector by lazy { sym(R.drawable.sym_build) }
    val Calculate: ImageVector by lazy { sym(R.drawable.sym_calculate) }
    val CalendarMonth: ImageVector by lazy { sym(R.drawable.sym_calendar_month) }
    val CalendarToday: ImageVector by lazy { sym(R.drawable.sym_calendar_today) }
    val CalendarViewWeek: ImageVector by lazy { sym(R.drawable.sym_calendar_view_week) }
    val CallSplit: ImageVector by lazy { sym(R.drawable.sym_call_split) }
    val Cancel: ImageVector by lazy { sym(R.drawable.sym_cancel) }
    val CardGiftcard: ImageVector by lazy { sym(R.drawable.sym_redeem) }
    val Category: ImageVector by lazy { sym(R.drawable.sym_category) }
    val Celebration: ImageVector by lazy { sym(R.drawable.sym_celebration) }
    val Chair: ImageVector by lazy { sym(R.drawable.sym_chair) }
    val Check: ImageVector by lazy { sym(R.drawable.sym_check) }
    val CheckBox: ImageVector by lazy { sym(R.drawable.sym_check_box) }
    val CheckBoxOutlineBlank: ImageVector by lazy { sym(R.drawable.sym_check_box_outline_blank) }
    val Checkroom: ImageVector by lazy { sym(R.drawable.sym_checkroom) }
    val ChevronRight: ImageVector by lazy { sym(R.drawable.sym_chevron_right) }
    val ChildCare: ImageVector by lazy { sym(R.drawable.sym_child_care) }
    val CleaningServices: ImageVector by lazy { sym(R.drawable.sym_cleaning_services) }
    val Close: ImageVector by lazy { sym(R.drawable.sym_close) }
    val Cloud: ImageVector by lazy { sym(R.drawable.sym_cloud) }
    val CloudOff: ImageVector by lazy { sym(R.drawable.sym_cloud_off) }
    val Code: ImageVector by lazy { sym(R.drawable.sym_code) }
    val Computer: ImageVector by lazy { sym(R.drawable.sym_computer) }
    val ConfirmationNumber: ImageVector by lazy { sym(R.drawable.sym_confirmation_number) }
    val ContentCopy: ImageVector by lazy { sym(R.drawable.sym_content_copy) }
    val ContentCut: ImageVector by lazy { sym(R.drawable.sym_content_cut) }
    val Contrast: ImageVector by lazy { sym(R.drawable.sym_contrast) }
    val CreditCard: ImageVector by lazy { sym(R.drawable.sym_credit_card) }
    val CurrencyBitcoin: ImageVector by lazy { sym(R.drawable.sym_currency_bitcoin) }
    val CurrencyExchange: ImageVector by lazy { sym(R.drawable.sym_currency_exchange) }
    val DataUsage: ImageVector by lazy { sym(R.drawable.sym_data_usage) }
    val DateRange: ImageVector by lazy { sym(R.drawable.sym_date_range) }
    val Delete: ImageVector by lazy { sym(R.drawable.sym_delete) }
    val DeleteForever: ImageVector by lazy { sym(R.drawable.sym_delete_forever) }
    val DeleteOutline: ImageVector by lazy { sym(R.drawable.sym_delete) }
    val DeliveryDining: ImageVector by lazy { sym(R.drawable.sym_moped) }
    val DensityMedium: ImageVector by lazy { sym(R.drawable.sym_density_medium) }
    val Devices: ImageVector by lazy { sym(R.drawable.sym_devices) }
    val DirectionsBus: ImageVector by lazy { sym(R.drawable.sym_directions_bus) }
    val DirectionsCar: ImageVector by lazy { sym(R.drawable.sym_directions_car) }
    val DocumentScanner: ImageVector by lazy { sym(R.drawable.sym_document_scanner) }
    val DonutLarge: ImageVector by lazy { sym(R.drawable.sym_donut_large) }
    val Download: ImageVector by lazy { sym(R.drawable.sym_download) }
    val DriveFileMove: ImageVector by lazy { sym(R.drawable.sym_drive_file_move) }
    val Edit: ImageVector by lazy { sym(R.drawable.sym_edit) }
    val ErrorOutline: ImageVector by lazy { sym(R.drawable.sym_error) }
    val Event: ImageVector by lazy { sym(R.drawable.sym_event) }
    val Face: ImageVector by lazy { sym(R.drawable.sym_face) }
    val Fastfood: ImageVector by lazy { sym(R.drawable.sym_fastfood) }
    val Favorite: ImageVector by lazy { sym(R.drawable.sym_favorite) }
    val FileOpen: ImageVector by lazy { sym(R.drawable.sym_file_open) }
    val FitnessCenter: ImageVector by lazy { sym(R.drawable.sym_fitness_center) }
    val Flight: ImageVector by lazy { sym(R.drawable.sym_flight) }
    val Folder: ImageVector by lazy { sym(R.drawable.sym_folder) }
    val FontDownload: ImageVector by lazy { sym(R.drawable.sym_font_download) }
    val FormatSize: ImageVector by lazy { sym(R.drawable.sym_format_size) }
    val Groups: ImageVector by lazy { sym(R.drawable.sym_groups) }
    val Handyman: ImageVector by lazy { sym(R.drawable.sym_handyman) }
    val Help: ImageVector by lazy { sym(R.drawable.sym_help) }
    val History: ImageVector by lazy { sym(R.drawable.sym_history) }
    val Home: ImageVector by lazy { sym(R.drawable.sym_home) }
    val Hotel: ImageVector by lazy { sym(R.drawable.sym_hotel) }
    val HourglassBottom: ImageVector by lazy { sym(R.drawable.sym_hourglass_bottom) }
    val Info: ImageVector by lazy { sym(R.drawable.sym_info) }
    val InfoOutlined: ImageVector by lazy { sym(R.drawable.sym_info) }
    val KeyboardArrowDown: ImageVector by lazy { sym(R.drawable.sym_keyboard_arrow_down) }
    val KeyboardArrowLeft: ImageVector by lazy { sym(R.drawable.sym_keyboard_arrow_left) }
    val KeyboardArrowRight: ImageVector by lazy { sym(R.drawable.sym_keyboard_arrow_right) }
    val LibraryAdd: ImageVector by lazy { sym(R.drawable.sym_library_add) }
    val LibraryBooks: ImageVector by lazy { sym(R.drawable.sym_library_books) }
    val Lightbulb: ImageVector by lazy { sym(R.drawable.sym_lightbulb) }
    val List: ImageVector by lazy { sym(R.drawable.sym_list) }
    val LiveTv: ImageVector by lazy { sym(R.drawable.sym_live_tv) }
    val LocalBar: ImageVector by lazy { sym(R.drawable.sym_local_bar) }
    val LocalCafe: ImageVector by lazy { sym(R.drawable.sym_local_cafe) }
    val LocalFireDepartment: ImageVector by lazy { sym(R.drawable.sym_local_fire_department) }
    val LocalGasStation: ImageVector by lazy { sym(R.drawable.sym_local_gas_station) }
    val LocalHospital: ImageVector by lazy { sym(R.drawable.sym_local_hospital) }
    val LocalLaundryService: ImageVector by lazy { sym(R.drawable.sym_local_laundry_service) }
    val LocalParking: ImageVector by lazy { sym(R.drawable.sym_local_parking) }
    val LocalPharmacy: ImageVector by lazy { sym(R.drawable.sym_local_pharmacy) }
    val LocalPizza: ImageVector by lazy { sym(R.drawable.sym_local_pizza) }
    val LocalTaxi: ImageVector by lazy { sym(R.drawable.sym_local_taxi) }
    val Lock: ImageVector by lazy { sym(R.drawable.sym_lock) }
    val MoreVert: ImageVector by lazy { sym(R.drawable.sym_more_vert) }
    val Movie: ImageVector by lazy { sym(R.drawable.sym_movie) }
    val MusicNote: ImageVector by lazy { sym(R.drawable.sym_music_note) }
    val Notes: ImageVector by lazy { sym(R.drawable.sym_notes) }
    val Notifications: ImageVector by lazy { sym(R.drawable.sym_notifications) }
    val NotificationsActive: ImageVector by lazy { sym(R.drawable.sym_notifications_active) }
    val NotificationsOff: ImageVector by lazy { sym(R.drawable.sym_notifications_off) }
    val OpenInNew: ImageVector by lazy { sym(R.drawable.sym_open_in_new) }
    val Palette: ImageVector by lazy { sym(R.drawable.sym_palette) }
    val Park: ImageVector by lazy { sym(R.drawable.sym_park) }
    val Payment: ImageVector by lazy { sym(R.drawable.sym_credit_card) }
    val Payments: ImageVector by lazy { sym(R.drawable.sym_payments) }
    val PedalBike: ImageVector by lazy { sym(R.drawable.sym_pedal_bike) }
    val Percent: ImageVector by lazy { sym(R.drawable.sym_percent) }
    val Pets: ImageVector by lazy { sym(R.drawable.sym_pets) }
    val PhoneAndroid: ImageVector by lazy { sym(R.drawable.sym_phone_android) }
    val PhoneIphone: ImageVector by lazy { sym(R.drawable.sym_phone_iphone) }
    val PhotoCamera: ImageVector by lazy { sym(R.drawable.sym_photo_camera) }
    val PieChart: ImageVector by lazy { sym(R.drawable.sym_pie_chart) }
    val PlayArrow: ImageVector by lazy { sym(R.drawable.sym_play_arrow) }
    val QuestionMark: ImageVector by lazy { sym(R.drawable.sym_question_mark) }
    val Receipt: ImageVector by lazy { sym(R.drawable.sym_receipt) }
    val ReceiptLong: ImageVector by lazy { sym(R.drawable.sym_receipt_long) }
    val Refresh: ImageVector by lazy { sym(R.drawable.sym_refresh) }
    val Remove: ImageVector by lazy { sym(R.drawable.sym_remove) }
    val RestartAlt: ImageVector by lazy { sym(R.drawable.sym_restart_alt) }
    val Restaurant: ImageVector by lazy { sym(R.drawable.sym_restaurant) }
    val Restore: ImageVector by lazy { sym(R.drawable.sym_settings_backup_restore) }
    val RestoreFromTrash: ImageVector by lazy { sym(R.drawable.sym_restore_from_trash) }
    val RoundedCorner: ImageVector by lazy { sym(R.drawable.sym_rounded_corner) }
    val Routine: ImageVector by lazy { sym(R.drawable.sym_routine) }
    val Save: ImageVector by lazy { sym(R.drawable.sym_save) }
    val Savings: ImageVector by lazy { sym(R.drawable.sym_savings) }
    val Schedule: ImageVector by lazy { sym(R.drawable.sym_schedule) }
    val School: ImageVector by lazy { sym(R.drawable.sym_school) }
    val ScreenRotation: ImageVector by lazy { sym(R.drawable.sym_screen_rotation) }
    val Search: ImageVector by lazy { sym(R.drawable.sym_search) }
    val SearchOff: ImageVector by lazy { sym(R.drawable.sym_search_off) }
    val Settings: ImageVector by lazy { sym(R.drawable.sym_settings) }
    val Share: ImageVector by lazy { sym(R.drawable.sym_share) }
    val Shield: ImageVector by lazy { sym(R.drawable.sym_shield) }
    val ShoppingBag: ImageVector by lazy { sym(R.drawable.sym_shopping_bag) }
    val ShoppingCart: ImageVector by lazy { sym(R.drawable.sym_shopping_cart) }
    val ShowChart: ImageVector by lazy { sym(R.drawable.sym_show_chart) }
    val Sms: ImageVector by lazy { sym(R.drawable.sym_sms) }
    val Sort: ImageVector by lazy { sym(R.drawable.sym_sort) }
    val Spa: ImageVector by lazy { sym(R.drawable.sym_spa) }
    val SportsBasketball: ImageVector by lazy { sym(R.drawable.sym_sports_basketball) }
    val SportsEsports: ImageVector by lazy { sym(R.drawable.sym_sports_esports) }
    val Star: ImageVector by lazy { sym(R.drawable.sym_star) }
    val Storefront: ImageVector by lazy { sym(R.drawable.sym_storefront) }
    val Subscriptions: ImageVector by lazy { sym(R.drawable.sym_subscriptions) }
    val SwapVert: ImageVector by lazy { sym(R.drawable.sym_swap_vert) }
    val Swipe: ImageVector by lazy { sym(R.drawable.sym_swipe) }
    val TextFields: ImageVector by lazy { sym(R.drawable.sym_text_fields) }
    val Today: ImageVector by lazy { sym(R.drawable.sym_today) }
    val Toolbar: ImageVector by lazy { sym(R.drawable.sym_toolbar) }
    val Train: ImageVector by lazy { sym(R.drawable.sym_train) }
    val TrendingDown: ImageVector by lazy { sym(R.drawable.sym_trending_down) }
    val TrendingUp: ImageVector by lazy { sym(R.drawable.sym_trending_up) }
    val Tune: ImageVector by lazy { sym(R.drawable.sym_tune) }
    val Undo: ImageVector by lazy { sym(R.drawable.sym_undo) }
    val Update: ImageVector by lazy { sym(R.drawable.sym_update) }
    val Upload: ImageVector by lazy { sym(R.drawable.sym_upload) }
    val UploadFile: ImageVector by lazy { sym(R.drawable.sym_upload_file) }
    val Vibration: ImageVector by lazy { sym(R.drawable.sym_vibration) }
    val VisibilityOff: ImageVector by lazy { sym(R.drawable.sym_visibility_off) }
    val VolunteerActivism: ImageVector by lazy { sym(R.drawable.sym_volunteer_activism) }
    val Wallpaper: ImageVector by lazy { sym(R.drawable.sym_wallpaper) }
    val Warning: ImageVector by lazy { sym(R.drawable.sym_warning) }
    val WarningAmber: ImageVector by lazy { sym(R.drawable.sym_warning) }
    val WaterDrop: ImageVector by lazy { sym(R.drawable.sym_water_drop) }
    val Wifi: ImageVector by lazy { sym(R.drawable.sym_wifi) }
    val Work: ImageVector by lazy { sym(R.drawable.sym_work) }
}
