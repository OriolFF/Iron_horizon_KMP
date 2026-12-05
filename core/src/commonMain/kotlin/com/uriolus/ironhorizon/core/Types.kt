package com.uriolus.ironhorizon.core

// game.h - shared game state for IRON HORIZON.

const val ARENA_R = 330.0f
const val MAX_OBST = 96
const val MAX_EN = 6
const val MAX_SHELL = 32
const val PLAYER_R = 3.0f
const val PLAYER_SHELL_SPEED = 150.0f
const val ENEMY_SHELL_SPEED = 95.0f
const val SHELL_RANGE = 260.0f

const val OB_PYRAMID = 0
const val OB_BLOCK = 1
const val OB_OBELISK = 2
const val OB_PYLON = 3

const val EK_HAMMER = 0
const val EK_STINGER = 1
const val EK_SEEKER = 2
const val EK_COUNT = 3

const val AS_SPAWN = 0
const val AS_ENGAGE = 1
const val AS_FLANK = 2
const val AS_EVADE = 3
const val AS_COVER = 4
const val AS_UNSTICK = 5
const val AS_COUNT = 6

const val ROLE_ANCHOR = 0
const val ROLE_FLANK = 1

class Obst {
    var x = 0f; var z = 0f; var r = 0f; var h = 0f; var s = 0f; var yaw = 0f
    var kind = 0
    fun copyFrom(o: Obst) { x = o.x; z = o.z; r = o.r; h = o.h; s = o.s; yaw = o.yaw; kind = o.kind }
}

class KindInfo(
    val maxF: Float, val maxR: Float, val turn: Float, // speeds (units/s) and hull turn rate (rad/s)
    val reload: Float, val pref: Float,                // seconds between shots, preferred fighting range
    val r: Float, val h: Float,                        // collision radius and hit height
    val score: Int,
    val turretK: Float,                                // turret turn rate multiplier
)

val KINDS = arrayOf(
    //       maxF   maxR  turn  reload pref   r     h     score turretK
    KindInfo(9.5f, 6.0f, 1.0f, 3.2f, 95.0f, 3.2f, 2.6f, 1000, 1.0f), // HAMMER: heavy tank
    KindInfo(17.0f, 10f, 1.9f, 1.9f, 58.0f, 2.8f, 1.9f, 2000, 1.6f), // STINGER: fast raider
    KindInfo(27.0f, 0.0f, 2.4f, 0.0f, 0.0f, 1.6f, 3.6f, 1500, 0.0f), // SEEKER: guided missile
)

class Enemy {
    var alive = false
    var kind = 0
    var x = 0f; var z = 0f; var y = 0f; var yaw = 0f; var tyaw = 0f; var spd = 0f; var vx = 0f; var vz = 0f
    var reload = 0f; var recoil = 0f
    var state = 0; var prevState = 0
    var stateT = 0f
    var role = 0
    var flankAng = 0f
    var flankDone = false
    var coverX = 0f; var coverZ = 0f
    var evadeYaw = 0f                                   // EVADE without a shell: drive this way
    var evadeThr = 0f; var evadeTurn = 0f; var evadeDur = 0f // EVADE: throttle (and turn) to hold, and for how long
    var jukeT = 0f                                      // EVADE without a shell: time to the next random speed change
    var aimOff = 0f; var aimedT = 0f; var stuckT = 0f; var age = 0f
    var orbit = 0f; var orbitT = 0f
    var los = false
    var lastShell = 0
    var blip = 0f; var blipX = 0f; var blipY = 0f       // radar

    fun reset() {
        alive = false; kind = 0; x = 0f; z = 0f; y = 0f; yaw = 0f; tyaw = 0f; spd = 0f; vx = 0f; vz = 0f
        reload = 0f; recoil = 0f; state = 0; prevState = 0; stateT = 0f; role = 0; flankAng = 0f; flankDone = false
        coverX = 0f; coverZ = 0f; evadeYaw = 0f; evadeThr = 0f; evadeTurn = 0f; evadeDur = 0f; jukeT = 0f
        aimOff = 0f; aimedT = 0f; stuckT = 0f; age = 0f; orbit = 0f; orbitT = 0f; los = false; lastShell = 0
        blip = 0f; blipX = 0f; blipY = 0f
    }
}

class Shell {
    var live = false; var owner = 0; var id = 0
    var x = 0f; var y = 0f; var z = 0f; var vx = 0f; var vz = 0f; var life = 0f
    fun reset() { live = false; owner = 0; id = 0; x = 0f; y = 0f; z = 0f; vx = 0f; vz = 0f; life = 0f }
}

class Player {
    var alive = false
    var x = 0f; var z = 0f; var yaw = 0f; var spd = 0f; var vx = 0f; var vz = 0f
    var reload = 0f; var armor = 0f; var hitT = 0f; var recoil = 0f; var shake = 0f; var deadT = 0f; var bumpT = 0f
    var lives = 0; var score = 0; var nextLife = 0
    fun reset() {
        alive = false; x = 0f; z = 0f; yaw = 0f; spd = 0f; vx = 0f; vz = 0f
        reload = 0f; armor = 0f; hitT = 0f; recoil = 0f; shake = 0f; deadT = 0f; bumpT = 0f
        lives = 0; score = 0; nextLife = 0
    }
}

class Skill(
    val react: Float,        // seconds before reacting to being aimed at
    val aimErr: Float,       // radians of random aim error per shot
    val turretRate: Float,   // rad/s
    val reloadK: Float,      // reload time multiplier
    val evadeChance: Float,  // chance to dodge a shell it sees coming
    val coverChance: Float,  // chance to hide behind an obstacle while reloading
    val flank: Boolean,      // squad tactics on
)

// effects
class Spark { var x = 0f; var y = 0f; var z = 0f; var vx = 0f; var vy = 0f; var vz = 0f; var life = 0f; var max = 0f; var col = 0 }
class Debris {
    var live = false
    var px = 0f; var py = 0f; var pz = 0f; var vx = 0f; var vy = 0f; var vz = 0f
    val a = FloatArray(3); val w = FloatArray(3)
    var life = 0f; var m: Mesh? = null; var scale = 0f; var col = 0
}
class Ring { var live = false; var x = 0f; var z = 0f; var r = 0f; var life = 0f; var col = 0 }
class Crack { var x0 = 0f; var y0 = 0f; var x1 = 0f; var y1 = 0f }
class Peak { var a = 0f; var w = 0f; var h = 0f }
class Lava { var a = 0f; var e = 0f; var va = 0f; var ve = 0f; var life = 0f }
