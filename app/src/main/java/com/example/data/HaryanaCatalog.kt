package com.example.data

data class HaryanaItemTemplate(
    val id: String,
    val genericName: String,
    val brandName: String,
    val packSize: String,
    val categoryChip: String,
    val productCategory: String,
    val unit: String,
    val defaultSellPrice: Double,
    val defaultStock: Double,
    val gstPercent: Double = 0.0,
    val keywords: String = ""
) {
    val displayName: String
        get() = if (packSize.isNotBlank()) {
            "$genericName — $brandName $packSize"
        } else {
            "$genericName — $brandName"
        }

    fun matches(query: String): Boolean {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return true
        return displayName.lowercase().contains(q) ||
            genericName.lowercase().contains(q) ||
            brandName.lowercase().contains(q) ||
            categoryChip.lowercase().contains(q) ||
            productCategory.lowercase().contains(q) ||
            keywords.lowercase().contains(q)
    }
}

val haryanaCategories: List<String> = listOf(
    "All",
    "Atta & Rice",
    "Dairy & Ghee",
    "Oil & Dal",
    "Masala & Sugar",
    "Snacks",
    "Drinks",
    "Care"
)

/**
 * Curated 70-item catalog of top-selling Haryana kirana & daily-use essentials
 * with realistic retail rates and generic + brand naming.
 */
val haryanaReadyCatalog: List<HaryanaItemTemplate> = listOf(
    // Atta & Rice (10 items)
    HaryanaItemTemplate("ar_1", "Gehu Atta", "Aashirvaad", "5kg", "Atta & Rice", "Grocery", "bag", 220.0, 10.0, 0.0, "aata wheat flour"),
    HaryanaItemTemplate("ar_2", "Gehu Atta", "Aashirvaad", "10kg", "Atta & Rice", "Grocery", "bag", 425.0, 8.0, 0.0, "aata wheat flour"),
    HaryanaItemTemplate("ar_3", "Chakki Atta", "Hafed Sohna", "10kg", "Atta & Rice", "Grocery", "bag", 390.0, 10.0, 0.0, "aata haryana local"),
    HaryanaItemTemplate("ar_4", "Chakki Atta", "Pillsbury", "5kg", "Atta & Rice", "Grocery", "bag", 215.0, 10.0, 0.0, "aata wheat flour"),
    HaryanaItemTemplate("ar_5", "Chakki Atta", "Local Loose", "1kg", "Atta & Rice", "Grocery", "kg", 38.0, 30.0, 0.0, "aata khula"),
    HaryanaItemTemplate("ar_6", "Basmati Rice", "India Gate", "1kg", "Atta & Rice", "Grocery", "pkt", 115.0, 20.0, 0.0, "chawal rice"),
    HaryanaItemTemplate("ar_7", "Rozana Basmati", "Daawat", "1kg", "Atta & Rice", "Grocery", "pkt", 95.0, 20.0, 0.0, "chawal rice"),
    HaryanaItemTemplate("ar_8", "Daily Rice", "Local Loose", "1kg", "Atta & Rice", "Grocery", "kg", 48.0, 30.0, 0.0, "chawal khula"),
    HaryanaItemTemplate("ar_9", "Daliya", "Patanjali", "500g", "Atta & Rice", "Grocery", "pkt", 45.0, 15.0, 0.0, "porridge wheat"),
    HaryanaItemTemplate("ar_10", "Poha", "Loose / Packed", "500g", "Atta & Rice", "Grocery", "pkt", 32.0, 20.0, 0.0, "chivda breakfast"),

    // Dairy & Ghee (10 items)
    HaryanaItemTemplate("dg_1", "Full Cream Milk", "Vita", "1L", "Dairy & Ghee", "Dairy", "pkt", 76.0, 15.0, 0.0, "doodh haryana"),
    HaryanaItemTemplate("dg_2", "Toned Milk", "Vita", "1L", "Dairy & Ghee", "Dairy", "pkt", 62.0, 15.0, 0.0, "doodh haryana"),
    HaryanaItemTemplate("dg_3", "Standard Milk", "Vita", "1L", "Dairy & Ghee", "Dairy", "pkt", 70.0, 12.0, 0.0, "doodh haryana"),
    HaryanaItemTemplate("dg_4", "Full Cream Milk", "Amul Gold", "1L", "Dairy & Ghee", "Dairy", "pkt", 66.0, 15.0, 0.0, "doodh"),
    HaryanaItemTemplate("dg_5", "Toned Milk", "Amul Taaza", "500ml", "Dairy & Ghee", "Dairy", "pkt", 28.0, 20.0, 0.0, "doodh"),
    HaryanaItemTemplate("dg_6", "Desi Ghee", "Vita", "1L", "Dairy & Ghee", "Dairy", "pkt", 615.0, 6.0, 12.0, "ghee haryana"),
    HaryanaItemTemplate("dg_7", "Desi Ghee", "Amul", "1L", "Dairy & Ghee", "Dairy", "pkt", 620.0, 6.0, 12.0, "ghee pure"),
    HaryanaItemTemplate("dg_8", "Dahi (Curd)", "Vita", "400g", "Dairy & Ghee", "Dairy", "pkt", 35.0, 15.0, 0.0, "curd dahi"),
    HaryanaItemTemplate("dg_9", "Fresh Paneer", "Amul", "200g", "Dairy & Ghee", "Dairy", "pkt", 90.0, 10.0, 0.0, "paneer cottage"),
    HaryanaItemTemplate("dg_10", "Salted Butter", "Amul", "100g", "Dairy & Ghee", "Dairy", "pkt", 60.0, 15.0, 12.0, "makhan butter"),

    // Oil & Dal (12 items)
    HaryanaItemTemplate("od_1", "Sarson Tel", "Fortune Kachi Ghani", "1L", "Oil & Dal", "Grocery", "btl", 210.0, 12.0, 5.0, "mustard oil"),
    HaryanaItemTemplate("od_2", "Sarson Tel", "P Mark", "1L", "Oil & Dal", "Grocery", "btl", 215.0, 10.0, 5.0, "mustard oil"),
    HaryanaItemTemplate("od_3", "Sarson Tel", "Engine", "1L", "Oil & Dal", "Grocery", "btl", 220.0, 10.0, 5.0, "mustard oil"),
    HaryanaItemTemplate("od_4", "Sarson Tel", "Dhara", "1L", "Oil & Dal", "Grocery", "pkt", 205.0, 10.0, 5.0, "mustard oil"),
    HaryanaItemTemplate("od_5", "Refined Oil", "Fortune Sunlite", "1L", "Oil & Dal", "Grocery", "pkt", 145.0, 15.0, 5.0, "oil soybean sunflower"),
    HaryanaItemTemplate("od_6", "Refined Oil", "Saffola Gold", "1L", "Oil & Dal", "Grocery", "pkt", 185.0, 10.0, 5.0, "oil healthy"),
    HaryanaItemTemplate("od_7", "Toor (Arhar) Dal", "Loose / Tata", "1kg", "Oil & Dal", "Pulses", "kg", 145.0, 20.0, 0.0, "dal arhar toor"),
    HaryanaItemTemplate("od_8", "Moong Dal Dhuli", "Loose / Packed", "1kg", "Oil & Dal", "Pulses", "kg", 120.0, 20.0, 0.0, "dal yellow moong"),
    HaryanaItemTemplate("od_9", "Chana Dal", "Loose / Packed", "1kg", "Oil & Dal", "Pulses", "kg", 95.0, 20.0, 0.0, "dal chana"),
    HaryanaItemTemplate("od_10", "Urad Dal", "Loose / Packed", "1kg", "Oil & Dal", "Pulses", "kg", 132.0, 15.0, 0.0, "dal urad black"),
    HaryanaItemTemplate("od_11", "Rajma", "Loose / Packed", "1kg", "Oil & Dal", "Pulses", "kg", 135.0, 15.0, 0.0, "kidney beans"),
    HaryanaItemTemplate("od_12", "Besan", "Fortune", "500g", "Oil & Dal", "Grocery", "pkt", 55.0, 20.0, 0.0, "gram flour"),

    // Masala & Sugar (10 items)
    HaryanaItemTemplate("ms_1", "Cheeni (Sugar)", "Local Loose", "1kg", "Masala & Sugar", "Grocery", "kg", 58.0, 40.0, 5.0, "sugar shakkar"),
    HaryanaItemTemplate("ms_2", "Namak (Salt)", "Tata Salt", "1kg", "Masala & Sugar", "Grocery", "pkt", 28.0, 30.0, 0.0, "salt namak"),
    HaryanaItemTemplate("ms_3", "Suji (Rava)", "Packed / Loose", "500g", "Masala & Sugar", "Grocery", "pkt", 30.0, 20.0, 0.0, "semolina"),
    HaryanaItemTemplate("ms_4", "Maida", "Packed / Loose", "500g", "Masala & Sugar", "Grocery", "pkt", 26.0, 20.0, 0.0, "flour refined"),
    HaryanaItemTemplate("ms_5", "Haldi Powder", "MDH", "200g", "Masala & Sugar", "Spices", "pkt", 68.0, 15.0, 5.0, "turmeric masala"),
    HaryanaItemTemplate("ms_6", "Lal Mirch Powder", "MDH", "200g", "Masala & Sugar", "Spices", "pkt", 88.0, 15.0, 5.0, "chilli masala"),
    HaryanaItemTemplate("ms_7", "Dhaniya Powder", "Catch", "200g", "Masala & Sugar", "Spices", "pkt", 62.0, 15.0, 5.0, "coriander masala"),
    HaryanaItemTemplate("ms_8", "Garam Masala", "MDH", "100g", "Masala & Sugar", "Spices", "pkt", 82.0, 12.0, 5.0, "masala spice"),
    HaryanaItemTemplate("ms_9", "Kitchen King", "MDH", "100g", "Masala & Sugar", "Spices", "pkt", 78.0, 12.0, 5.0, "masala sabzi"),
    HaryanaItemTemplate("ms_10", "Jeera (Cumin)", "Loose / Packed", "100g", "Masala & Sugar", "Spices", "pkt", 48.0, 15.0, 5.0, "jeera spice"),

    // Snacks (10 items)
    HaryanaItemTemplate("sn_1", "Glucose Biscuit", "Parle-G", "80g", "Snacks", "Snacks", "pkt", 10.0, 40.0, 18.0, "biscuit parle"),
    HaryanaItemTemplate("sn_2", "Butter Biscuit", "Britannia Good Day", "100g", "Snacks", "Snacks", "pkt", 30.0, 24.0, 18.0, "biscuit"),
    HaryanaItemTemplate("sn_3", "Marie Biscuit", "Britannia Marie Gold", "120g", "Snacks", "Snacks", "pkt", 25.0, 24.0, 18.0, "biscuit"),
    HaryanaItemTemplate("sn_4", "Cream Biscuit", "Britannia Bourbon", "120g", "Snacks", "Snacks", "pkt", 35.0, 20.0, 18.0, "biscuit"),
    HaryanaItemTemplate("sn_5", "Masala Noodles", "Maggi", "70g", "Snacks", "Snacks", "pkt", 14.0, 36.0, 12.0, "noodle instant"),
    HaryanaItemTemplate("sn_6", "Aloo Bhujia", "Haldiram", "200g", "Snacks", "Snacks", "pkt", 55.0, 18.0, 12.0, "namkeen snack"),
    HaryanaItemTemplate("sn_7", "Namkeen Mixture", "Bikano", "200g", "Snacks", "Snacks", "pkt", 52.0, 18.0, 12.0, "namkeen bhujia"),
    HaryanaItemTemplate("sn_8", "Classic Chips", "Lay's", "50g", "Snacks", "Snacks", "pkt", 20.0, 24.0, 12.0, "chips wafers"),
    HaryanaItemTemplate("sn_9", "Masala Munch", "Kurkure", "82g", "Snacks", "Snacks", "pkt", 20.0, 24.0, 12.0, "snack puffs"),
    HaryanaItemTemplate("sn_10", "Rusk Toast", "Britannia", "200g", "Snacks", "Snacks", "pkt", 38.0, 15.0, 18.0, "toast chai"),

    // Drinks (8 items)
    HaryanaItemTemplate("dr_1", "Chai Patti", "Red Label", "250g", "Drinks", "Beverages", "pkt", 145.0, 15.0, 5.0, "tea chai"),
    HaryanaItemTemplate("dr_2", "Chai Patti", "Tata Tea Gold", "250g", "Drinks", "Beverages", "pkt", 160.0, 12.0, 5.0, "tea chai"),
    HaryanaItemTemplate("dr_3", "Chai Patti", "Wagh Bakri", "250g", "Drinks", "Beverages", "pkt", 155.0, 12.0, 5.0, "tea chai"),
    HaryanaItemTemplate("dr_4", "Instant Coffee", "Nescafe Classic", "50g", "Drinks", "Beverages", "jar", 185.0, 10.0, 18.0, "coffee"),
    HaryanaItemTemplate("dr_5", "Cold Drink", "Coca-Cola", "750ml", "Drinks", "Beverages", "btl", 40.0, 24.0, 28.0, "pepsi thumsup soda"),
    HaryanaItemTemplate("dr_6", "Cold Drink", "Sprite", "750ml", "Drinks", "Beverages", "btl", 40.0, 24.0, 28.0, "limca soda"),
    HaryanaItemTemplate("dr_7", "Mineral Water", "Bisleri", "1L", "Drinks", "Beverages", "btl", 20.0, 30.0, 18.0, "paani water"),
    HaryanaItemTemplate("dr_8", "Mango Drink", "Frooti", "200ml", "Drinks", "Beverages", "pkt", 15.0, 24.0, 12.0, "juice maaza"),

    // Care (10 items)
    HaryanaItemTemplate("cr_1", "Nahane ka Sabun", "Lux", "100g", "Care", "Personal Care", "pcs", 36.0, 24.0, 18.0, "soap bath"),
    HaryanaItemTemplate("cr_2", "Antiseptic Soap", "Dettol", "100g", "Care", "Personal Care", "pcs", 40.0, 20.0, 18.0, "sabun soap"),
    HaryanaItemTemplate("cr_3", "Bath Soap", "Lifebuoy", "100g", "Care", "Personal Care", "pcs", 32.0, 24.0, 18.0, "sabun soap"),
    HaryanaItemTemplate("cr_4", "Detergent Powder", "Surf Excel", "1kg", "Care", "Household", "pkt", 142.0, 15.0, 18.0, "surf washing"),
    HaryanaItemTemplate("cr_5", "Detergent Powder", "Tide", "1kg", "Care", "Household", "pkt", 118.0, 15.0, 18.0, "surf washing"),
    HaryanaItemTemplate("cr_6", "Detergent Powder", "Wheel", "1kg", "Care", "Household", "pkt", 75.0, 20.0, 18.0, "surf washing"),
    HaryanaItemTemplate("cr_7", "Toothpaste", "Colgate Strong", "100g", "Care", "Personal Care", "pcs", 68.0, 18.0, 18.0, "manjan paste"),
    HaryanaItemTemplate("cr_8", "Dishwash Bar", "Vim", "200g", "Care", "Household", "pcs", 25.0, 25.0, 18.0, "bartan soap"),
    HaryanaItemTemplate("cr_9", "Hair Oil", "Parachute", "100ml", "Care", "Personal Care", "btl", 45.0, 15.0, 18.0, "tel coconut"),
    HaryanaItemTemplate("cr_10", "Toilet Cleaner", "Harpic", "500ml", "Care", "Household", "btl", 105.0, 12.0, 18.0, "cleaner bath")
)
