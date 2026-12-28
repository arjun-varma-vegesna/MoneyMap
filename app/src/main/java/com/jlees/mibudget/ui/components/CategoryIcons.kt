package com.jlees.mibudget.ui.components

import com.jlees.mibudget.ui.common.Sym

import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Icons available for categories. Keys are stored in the database / export, so only ever
 * add keys — never rename them.
 */
object CategoryIcons {
    /** One icon a category can use: its stored key, what a screen reader says, and its symbol (loaded when it's drawn). */
    class Entry(val key: String, val label: String, private val symbol: () -> ImageVector) {
        val icon: ImageVector get() = symbol()
    }

    val all: List<Entry> = listOf(
        Entry("folder", "Folder") { Sym.Folder },
        Entry("home", "Home") { Sym.Home },
        Entry("handyman", "Repairs") { Sym.Handyman },
        Entry("chair", "Furniture") { Sym.Chair },
        Entry("bolt", "Electricity") { Sym.Bolt },
        Entry("lightbulb", "Light bulb") { Sym.Lightbulb },
        Entry("water", "Water") { Sym.WaterDrop },
        Entry("fire", "Heating") { Sym.LocalFireDepartment },
        Entry("wifi", "Internet") { Sym.Wifi },
        Entry("phone", "Phone") { Sym.PhoneAndroid },
        Entry("delete", "Trash") { Sym.Delete },
        Entry("cart", "Groceries") { Sym.ShoppingCart },
        Entry("restaurant", "Restaurant") { Sym.Restaurant },
        Entry("fastfood", "Fast food") { Sym.Fastfood },
        Entry("coffee", "Coffee") { Sym.LocalCafe },
        Entry("delivery", "Delivery") { Sym.DeliveryDining },
        Entry("bar", "Bar") { Sym.LocalBar },
        Entry("pizza", "Pizza") { Sym.LocalPizza },
        Entry("car", "Car") { Sym.DirectionsCar },
        Entry("gas", "Fuel") { Sym.LocalGasStation },
        Entry("parking", "Parking") { Sym.LocalParking },
        Entry("taxi", "Taxi") { Sym.LocalTaxi },
        Entry("bus", "Bus") { Sym.DirectionsBus },
        Entry("train", "Train") { Sym.Train },
        Entry("bike", "Bike") { Sym.PedalBike },
        Entry("build", "Tools") { Sym.Build },
        Entry("movie", "Movies") { Sym.Movie },
        Entry("tv", "TV") { Sym.LiveTv },
        Entry("games", "Games") { Sym.SportsEsports },
        Entry("music", "Music") { Sym.MusicNote },
        Entry("ticket", "Tickets") { Sym.ConfirmationNumber },
        Entry("brush", "Hobbies") { Sym.Brush },
        Entry("bag", "Shopping") { Sym.ShoppingBag },
        Entry("checkroom", "Clothing") { Sym.Checkroom },
        Entry("devices", "Electronics") { Sym.Devices },
        Entry("cleaning", "Cleaning") { Sym.CleaningServices },
        Entry("store", "Store") { Sym.Storefront },
        Entry("health", "Health") { Sym.Favorite },
        Entry("hospital", "Hospital") { Sym.LocalHospital },
        Entry("pharmacy", "Pharmacy") { Sym.LocalPharmacy },
        Entry("fitness", "Fitness") { Sym.FitnessCenter },
        Entry("face", "Personal care") { Sym.Face },
        Entry("shield", "Insurance") { Sym.Shield },
        Entry("spa", "Spa") { Sym.Spa },
        Entry("apps", "Apps") { Sym.Apps },
        Entry("cloud", "Cloud") { Sym.Cloud },
        Entry("school", "School") { Sym.School },
        Entry("book", "Books") { Sym.AutoStories },
        Entry("flight", "Flights") { Sym.Flight },
        Entry("hotel", "Hotel") { Sym.Hotel },
        Entry("beach", "Vacation") { Sym.BeachAccess },
        Entry("gift", "Gifts") { Sym.CardGiftcard },
        Entry("donate", "Donations") { Sym.VolunteerActivism },
        Entry("pets", "Pets") { Sym.Pets },
        Entry("child", "Kids") { Sym.ChildCare },
        Entry("card", "Card") { Sym.CreditCard },
        Entry("receipt", "Receipt") { Sym.Receipt },
        Entry("bank", "Bank") { Sym.AccountBalance },
        Entry("savings", "Savings") { Sym.Savings },
        Entry("payments", "Cash") { Sym.Payments },
        Entry("work", "Work") { Sym.Work },
        Entry("celebration", "Celebrations") { Sym.Celebration },
        Entry("star", "Star") { Sym.Star },
        Entry("sports", "Sports") { Sym.SportsBasketball },
        Entry("park", "Outdoors") { Sym.Park },
        Entry("laundry", "Laundry") { Sym.LocalLaundryService },
        Entry("haircut", "Haircut") { Sym.ContentCut },
        Entry("subscriptions", "Subscriptions") { Sym.Subscriptions },
        Entry("computer", "Computer") { Sym.Computer },
        Entry("category", "Other") { Sym.Category },
    )

    private val byKey = all.associateBy { it.key }

    /** Only the one asked for is loaded (not every category's symbol at once). */
    fun get(key: String?): ImageVector = (byKey[key] ?: byKey.getValue("folder")).icon
}

/** Palette offered when picking a category color. */
val CategoryColors: List<Long> = listOf(
    0xFFE53935, 0xFFD81B60, 0xFF8E24AA, 0xFF5E35B1, 0xFF3949AB, 0xFF1E88E5, 0xFF039BE5, 0xFF00ACC1,
    0xFF00897B, 0xFF43A047, 0xFF7CB342, 0xFFC0CA33, 0xFFFDD835, 0xFFFFB300, 0xFFFB8C00, 0xFFF4511E,
    0xFF6D4C41, 0xFF757575, 0xFF546E7A, 0xFF2E5E4E,
)
