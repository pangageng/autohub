package id.autohub.app.hub

/** Mobil sedang berjalan (dari layar Dashboard atau Mirroring multi-sentuh). Joystick HP berhenti mengirim selama ini. */
object DriveState {
    @Volatile var moving = false
}
