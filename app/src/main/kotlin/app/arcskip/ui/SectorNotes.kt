package app.arcskip.ui

import app.arcskip.sim.Tuning

/**
 * The names of the five worlds and one line for each of the fifty sectors, for the Sectors list. Every hazard is named in the sector where
 * the sim first deals it ([Tuning.POOL_FROM] and the special hazards of s12): asteroid field from sector 2, debris ring 4, solar flare 6,
 * drift mine 8, orbital tether 11, gravity well 13, sweeping beacon 15, split gate 17, three-armed rotor 21, space pirates 23, EMP disruptor
 * 25, ricochet shield 27, twin comets 31, ion storm 33, phase barrier 35, magnetic repulsor 37, black hole 41 and singularity cascade 44.
 */
object SectorNotes {
    val WORLD_NAMES = arrayOf("Outer Reach", "Asteroid Belt", "Corsair Space", "The Abyss", "The Core")

    private val NOTES = arrayOf(
        // World 1: Outer Reach
        "Calm start", "Asteroid hazards and reverse orbits", "Drifting planets", "Pulsing planets and debris rings", "Tighter rings, faster spin",
        "Solar flares and double hazards", "More doubles and drifting", "Drift mines", "Crowded sky", "Gauntlet: a silver medal here opens World 2",
        // World 2: Asteroid Belt
        "Orbital tethers online", "Asteroid belts, faster and tighter", "Gravity wells bend your path", "Longer jumps, hazard clusters", "Sweeping beacon cones",
        "Tethers and reverse spin", "Split gates slide apart", "Narrow beacon windows", "Belt hazard chains", "Asteroid Belt gauntlet",
        // World 3: Corsair Space
        "Three-armed rotors", "Faster rotors", "Space pirate interceptors", "Narrow rotor gaps", "EMP disruptors stop the pull",
        "Rotors and gravity wells", "Ricochet shield arcs", "Rotors and pirates", "Corsair blockade", "Corsair Space gauntlet",
        // World 4: The Abyss
        "Twin icy comets", "Crossing comets", "Ion storm corridors", "Comets and rotors", "Phase barriers toggle",
        "Crowded lanes", "Magnetic repulsor fields", "Storm lanes", "Abyssal convergence", "The Abyss gauntlet",
        // World 5: The Core
        "Black hole horizons", "Triple hazards", "Tidal pulls", "Singularity cascades", "Tighter rings, third hazards",
        "Core tidal shear", "Zero-margin orbits", "Relativistic corridors", "Event horizon approach", "The Core: the final sector, and no end",
    )

    fun of(sector: Int): String = NOTES.getOrElse(sector) { "" }

}
