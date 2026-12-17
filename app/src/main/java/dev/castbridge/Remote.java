package dev.castbridge;

enum Remote {
    LG(9000, 0x20df, 0x10, 0x40, 0xc0, 0x90, 0x00, 0x80),
    SAMSUNG(4500, 0xe0e0, 0x40, 0xe0, 0xd0, 0xf0, 0x48, 0x08);

    enum Key { POWER, LOUDER, QUIETER, MUTE, NEXT, PREVIOUS }
    final int header, address;
    final int[] codes;

    Remote(int header, int address, int... codes) {
        this.header = header;
        this.address = address;
        this.codes = codes;
    }

    // Common remote codes written in transmission order, most significant bit first.
    int[] pattern(Key key) {
        int command = codes[key.ordinal()];
        int word = address << 16 | command << 8 | (command ^ 0xff);
        int[] pulses = new int[67];
        pulses[0] = header;
        pulses[1] = 4500;
        for (int i = 0; i < 32; i++) {
            pulses[2 + 2*i] = 560;
            pulses[3 + 2*i] = (word & (1 << (31-i))) == 0 ? 560 : 1690;
        }
        pulses[66] = 560;
        return pulses;
    }
}
