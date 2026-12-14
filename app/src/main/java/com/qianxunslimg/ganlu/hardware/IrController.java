package com.qianxunslimg.ganlu.hardware;

import android.content.Context;
import android.hardware.ConsumerIrManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Direct non-root hardware IR blaster wrapper via ConsumerIrManager.
 * Supports standard NEC 38kHz encoding as well as custom raw microsecond pulse sequences.
 */
public class IrController {
    private final ConsumerIrManager irManager;

    public IrController(Context context) {
        this.irManager = (ConsumerIrManager) context.getSystemService(Context.CONSUMER_IR_SERVICE);
    }

    public boolean hasIrEmitter() {
        return irManager != null && irManager.hasIrEmitter();
    }

    public String getHardwareSummary() {
        if (!hasIrEmitter()) {
            return "当前设备未检测到硬件红外发射器";
        }
        try {
            ConsumerIrManager.CarrierFrequencyRange[] ranges = irManager.getCarrierFrequencies();
            if (ranges == null || ranges.length == 0) {
                return "硬件红外就绪（默认 38kHz）";
            }
            StringBuilder sb = new StringBuilder("硬件红外就绪 · 支持载波: ");
            for (int i = 0; i < ranges.length; i++) {
                if (i > 0) sb.append(", ");
                sb.append(ranges[i].getMinFrequency() / 1000)
                        .append("~")
                        .append(ranges[i].getMaxFrequency() / 1000)
                        .append("kHz");
            }
            return sb.toString();
        } catch (Throwable t) {
            return "硬件红外就绪";
        }
    }

    /**
     * Encode standard 32-bit NEC frame (address, ~address, command, ~command) at 38kHz.
     * Times are in microseconds.
     */
    public static int[] encodeNec(int address, int command) {
        int addr = address & 0xFF;
        int addrInv = (~addr) & 0xFF;
        int cmd = command & 0xFF;
        int cmdInv = (~cmd) & 0xFF;

        List<Integer> pulses = new ArrayList<>(68);
        // Leading pulse burst + space
        pulses.add(9000);
        pulses.add(4500);

        appendByteLsb(pulses, addr);
        appendByteLsb(pulses, addrInv);
        appendByteLsb(pulses, cmd);
        appendByteLsb(pulses, cmdInv);

        // Trailing pulse
        pulses.add(560);

        int[] arr = new int[pulses.size()];
        for (int i = 0; i < pulses.size(); i++) {
            arr[i] = pulses.get(i);
        }
        return arr;
    }

    private static void appendByteLsb(List<Integer> pulses, int value) {
        for (int bit = 0; bit < 8; bit++) {
            pulses.add(560);
            if (((value >> bit) & 1) == 1) {
                pulses.add(1690);
            } else {
                pulses.add(560);
            }
        }
    }

    public void transmitNec(int address, int command) {
        if (!hasIrEmitter()) {
            throw new IllegalStateException("设备无红外发射器");
        }
        irManager.transmit(38000, encodeNec(address, command));
    }

    public void transmitRaw(int frequencyHz, int[] patternMicros) {
        if (!hasIrEmitter()) {
            throw new IllegalStateException("设备无红外发射器");
        }
        if (patternMicros == null || patternMicros.length == 0) {
            throw new IllegalArgumentException("脉冲序列为空");
        }
        irManager.transmit(frequencyHz, patternMicros);
    }

    public static int[] parseRawPattern(String raw) {
        String[] parts = raw.trim().split("[,\\s]+");
        List<Integer> nums = new ArrayList<>();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            int v = Integer.parseInt(p.trim());
            if (v <= 0) throw new IllegalArgumentException("脉宽必须为正整数: " + p);
            nums.add(v);
        }
        if (nums.isEmpty()) {
            throw new IllegalArgumentException("请输入逗号或空格分隔的微秒脉宽序列");
        }
        int[] out = new int[nums.size()];
        for (int i = 0; i < nums.size(); i++) out[i] = nums.get(i);
        return out;
    }
}
