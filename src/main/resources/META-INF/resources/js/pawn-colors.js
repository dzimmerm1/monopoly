// Lanco Landlords pawn colours: one fixed colour per pawn, shared by the board (js/board.js) and the player boxes
// (js/ll-client.js), and kept apart from the colour-group bands. Icons are drawn in the colour with an ink outline,
// so the white penguin and the near-black top hat both read on cream and on dark backgrounds.

export const PAWN_COLORS = {
    DUCK: '#00897B',
    CAR: '#7B1FA2',
    TOP_HAT: '#212121',
    BATTLESHIP: '#78909C',
    DOG: '#AFB42B',
    WHEELBARROW: '#00B8D4',
    PENGUIN: '#FFFFFF',
};

export const PAWN_OUTLINE = '#3B2F2A';

/** The pawn's colour, or ink for an unknown pawn. */
export function pawnColor(pawn) {
    return PAWN_COLORS[pawn] || PAWN_OUTLINE;
}
