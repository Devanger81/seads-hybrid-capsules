package org.seads.capsules.core

/**
 * Curated zero-PII public/fictional demonstration capsules matching the Web SEADs vault byte-for-byte.
 */
object SampleCapsules {
  fun buildAll(): List<SeadCapsule> = listOf(
    SeadCapsuleEngine.createSeadCapsule(
      id = "sead-clara-homestead-1958",
      title = "Clara Holloway Homestead & Kitchen Heirloom",
      subtitle = "Three generations of sourdough ratios, orchard grafts, well winterization & family letters",
      steward = "Holloway Family Archive (Offline Legacy Seed)",
      category = "Family Legacy",
      createdAt = "2026-11-01T14:00:00.000Z",
      description = "Demonstrates why irreplaceable family voices, exact heirloom measurements, and rural homestead instructions belong in a user-owned .sead capsule that survives cloud shutdowns and account lockouts.",
      rawRecords = listOf(
        SeadRecord(
          id = "clara-01",
          title = "1958 Rye Sourdough Mother Revival Ratio",
          author = "Clara Holloway",
          recordedAt = "1994-10-14",
          tags = listOf("sourdough", "kitchen", "bread", "recipe", "salt"),
          content = "If the crock has sat dormant in the root cellar all winter, never throw out the gray hooch on top—stir it straight back in first. Whisk 60 grams of dormant starter with 120 grams of lukewarm well water at 82 degrees Fahrenheit and 120 grams of stone-ground dark rye flour. For the final hearth loaf, fold in exactly 11 grams of fine sea salt per 500 grams of flour; never use iodized table salt or it will sluggishly stall the wild yeast.",
        ),
        SeadRecord(
          id = "clara-02",
          title = "North Pasture Deep-Freeze Well House Protocol",
          author = "Arthur & Clara Holloway",
          recordedAt = "2003-01-19",
          tags = listOf("well", "winter", "freeze", "plumbing", "homestead"),
          content = "Whenever the barometer drops with a northwest wind below 15 degrees Fahrenheit, shut the brass gate valve feeding the orchard hydrant before sundown and open the brass bleeder petcock two full turns until you hear air hiss into the gravel pit. Leave the 60-watt incandescent trouble lamp clipped twelve inches beneath the pressure switch; LED bulbs do not radiate enough sensible heat to keep the diaphragm line from freezing solid.",
        ),
        SeadRecord(
          id = "clara-03",
          title = "Cast-Iron Skillet Buttermilk Cornbread (No Sugar)",
          author = "Clara Holloway",
          recordedAt = "2008-11-22",
          tags = listOf("cornbread", "skillet", "recipe", "kitchen"),
          content = "Preheat the Griswold number 8 cast-iron skillet dry in a 450 degree Fahrenheit oven for twelve full minutes before swirling in two tablespoons of rendered bacon drippings. Whisk 2 cups coarse white stone-ground cornmeal, 1 teaspoon baking soda, 3/4 teaspoon kosher salt, 1 farm egg, and 1.75 cups full-fat cultured buttermilk. Pour into the smoking-hot fat so the crust blisters crisp immediately, and bake 22 minutes until the rim pulls clean.",
        ),
        SeadRecord(
          id = "clara-04",
          title = "Letter to the Grandkids on Keeping Tangible Records",
          author = "Clara Holloway",
          recordedAt = "2021-06-09",
          tags = listOf("letter", "memory", "legacy", "family"),
          content = "Do not trust rented servers with the names of the people who built your porch or the stories of how we made it through the blizzard of seventy-eight. Platforms change owners, terms of service change overnight, and passwords die with the person who held them. Keep what matters in a form your own hands control, verifiable word for word, even when the telephone lines are down in the ice.",
        ),
      ),
    ),
    SeadCapsuleEngine.createSeadCapsule(
      id = "sead-aerospace-turbine-sop",
      title = "Hangar-7 Avionics & Turbine Maintenance SOP",
      subtitle = "RF-shielded hangar torque specs, hydraulic nitrogen curves & cold-soak avionics limits",
      steward = "AeroLine Fleet Engineering QA (Enterprise Seed)",
      category = "Enterprise SOP",
      createdAt = "2026-11-10T09:30:00.000Z",
      description = "Demonstrates commercial B2B field deployment: technicians in RF-shielded hangars or offshore rigs query signed engineering manuals offline via on-device AI while cryptographic verification blocks any hallucinated torque or PSI value.",
      rawRecords = listOf(
        SeadRecord(
          id = "aero-01",
          title = "Accessory Gearbox Mounting Flange Torque & Safety-Wire Spec",
          author = "Propulsion Structures Engineering Rev 14",
          recordedAt = "2026-04-18",
          tags = listOf("torque", "gearbox", "inconel", "lockwire", "turbine"),
          content = "Inspect all twelve Inconel 718 twelve-point mounting bolts for thread galling and coat threads lightly with approved dry-film molybdenum disulfide paste. Tighten in a three-pass star sequence to 28 foot-pounds, then 42 foot-pounds, and finish at strictly 54.5 foot-pounds using a calibrated digital torque wrench; secure pairs in a positive-pull orientation with 0.032-inch corrosion-resistant steel lockwire at 7 to 9 twists per inch.",
        ),
        SeadRecord(
          id = "aero-02",
          title = "Main Landing Gear Hydraulic Accumulator Nitrogen Pre-Charge",
          author = "Hydraulics & Flight Controls Standard 09-B",
          recordedAt = "2026-07-09",
          tags = listOf("hydraulics", "nitrogen", "psi", "accumulator", "hangar"),
          content = "Depressurize both Yellow and Green hydraulic manifolds to zero gauge pressure before attaching the high-pressure charging rig. At an ambient hangar temperature of 70 degrees Fahrenheit, pre-charge the accumulator exclusively with dry Oil-Free Grade A nitrogen to 1,200 PSI plus or minus 15 PSI, compensating by adding 4.2 PSI for every degree Fahrenheit above 70 or subtracting 4.2 PSI per degree below 70.",
        ),
        SeadRecord(
          id = "aero-03",
          title = "Lithium-Iron Standby Avionics Bus Sub-Zero Ramp Soak Protocol",
          author = "Avionics Electrical Systems Bulletin 221",
          recordedAt = "2026-09-27",
          tags = listOf("avionics", "battery", "cold-soak", "bus", "charging"),
          content = "Following an unheated overnight ramp soak where airframe skin temperature drops below minus 18 degrees Celsius, main generator tie-in to the 28-volt lithium-iron standby pack must remain inhibited. Engage external ground power to run the internal Kapton cell heaters for 14 minutes until pack core thermistors read at least plus 4 degrees Celsius before closing the charging contactor, preventing metallic lithium plating on the anode.",
        ),
      ),
    ),
    SeadCapsuleEngine.createSeadCapsule(
      id = "sead-grid-down-field-manual",
      title = "Rural Grid-Down & Storm Resilience Field Seed",
      subtitle = "Offline-first water purification, generator load shedding & emergency radio frequencies",
      steward = "Midwest Community Preparedness Collective",
      category = "Field Resilience",
      createdAt = "2026-11-18T18:15:00.000Z",
      description = "Built for ice storms and fiber cuts when cloud assistants return 'No Internet Connection' right when exact ratios and wattages matter most.",
      rawRecords = listOf(
        SeadRecord(
          id = "field-01",
          title = "Emergency Potable Water Chlorination & Boiling Thresholds",
          author = "EPA / USPHS Public Domain Field Standard",
          recordedAt = "2025-03-01",
          tags = listOf("water", "purification", "bleach", "emergency", "storm"),
          content = "Boiling at a rolling boil for 60 full seconds (or 3 minutes above 6,500 feet elevation) remains the surest pathogen kill. When fuel is scarce, use plain unscented household liquid bleach containing 6% to 8.25% sodium hypochlorite: add exactly 8 drops (0.5 milliliters) per gallon of clear water, or 16 drops per gallon if the water remains cloudy after cloth filtration, stir thoroughly, and let stand 30 minutes before drinking.",
        ),
        SeadRecord(
          id = "field-02",
          title = "Transfer Switch Interlock & Furnace Startup Surge Budget",
          author = "Rural Microgrid Engineering Notes",
          recordedAt = "2025-11-04",
          tags = listOf("generator", "furnace", "power", "transfer-switch", "winter"),
          content = "Never energize the generator inlet before flipping the main 200-amp utility breaker OFF via the mechanical interlock plate to prevent lethal backfeed onto downed linemen's wires. Shed electric resistance loads (clothes dryer and range) first: a modern 95% AFUE natural-gas furnace with an ECM blower draws only 320 to 450 running watts after a brief 900-watt inrush, allowing a 2,400-watt inverter generator to heat the entire house alongside a refrigerator.",
        ),
      ),
    ),
  )
}
