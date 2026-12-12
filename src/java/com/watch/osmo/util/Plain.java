package com.watch.osmo.util;

/**
 * Turns the client's technical failure reasons into one short sentence a watch user can act on, with a
 * two-letter code appended for support ("· PA").
 *
 * <p>The client's reasons are written for the log — they name DUML commands, GATT statuses and HTTP
 * ports, which is right there and unreadable on a 226 dp screen. The code is what the user can quote
 * back ("报错 PA"), and what the log line keeps in full.
 */
public final class Plain {

    private Plain() {
        // static API only
    }

    /** One short sentence plus the code, e.g. {@code "相机没同意配对，请先开机 · PA"}. */
    public static String of(String raw) {
        String r = raw == null ? "" : raw;
        if (r.contains(" · ")) {
            return r;   // already one short sentence with its code
        }
        // Order matters: the most specific cause first, the transport last.
        if (r.contains("拒绝配对") || r.contains("配对失败") || r.contains("0x07/45")) {
            return "相机没同意配对，请先开机 · PA";
        }
        if (r.contains("文件列表") || r.contains("清单")) {
            return "相机没给出照片列表，再试一次 · LS";
        }
        if (r.contains("空间不足")) {
            return "手表空间不够 · ST";
        }
        if (r.contains("权限")) {
            return "缺少权限，请在设置里允许 · PM";
        }
        if (r.contains("取消")) {
            return "已取消 · CN";
        }
        if (r.contains("Wi-Fi") || r.contains("WiFi") || r.contains("wifi")
                || r.contains("热点") || r.contains("网络") || r.contains("AP ")) {
            return "连不上相机热点，再试一次 · WF";
        }
        if (r.contains("数据链路") || r.contains("9004") || r.contains("10004")
                || r.contains("相机没回应")) {
            return "相机没回应，再试一次 · LN";
        }
        if (r.contains("蓝牙") || r.contains("GATT") || r.contains("BLE")) {
            return "蓝牙连不上，靠近相机再试 · BT";
        }
        if (r.contains("超时") || r.contains("没进展") || r.contains("没响应")) {
            return "相机没响应，再试一次 · TO";
        }
        return "出了点小问题，再试一次 · XX";
    }
}
