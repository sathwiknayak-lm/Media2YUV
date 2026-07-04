package com.example.h264decoderapp;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Splits a raw H.264 Annex-B elementary stream (.h264/.264/.avc — no container)
 * into individual NAL units. Each returned unit keeps its start code prefix,
 * since MediaCodec accepts Annex-B NAL units fed one at a time this way.
 */
public class AnnexBParser {

    private AnnexBParser() {
    }

    public static List<byte[]> splitNalUnits(byte[] data) {
        List<Integer> starts = new ArrayList<>();
        int i = 0;
        while (i <= data.length - 3) {
            if (data[i] == 0 && data[i + 1] == 0 && data[i + 2] == 1) {
                starts.add(i);
                i += 3;
            } else {
                i++;
            }
        }

        List<byte[]> nalUnits = new ArrayList<>();
        for (int n = 0; n < starts.size(); n++) {
            int start = starts.get(n);
            int end = (n + 1 < starts.size()) ? starts.get(n + 1) : data.length;
            nalUnits.add(Arrays.copyOfRange(data, start, end));
        }
        return nalUnits;
    }
}