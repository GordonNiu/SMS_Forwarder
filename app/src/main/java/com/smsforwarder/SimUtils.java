package com.smsforwarder;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class SimUtils {
    public static final int SLOT_UNKNOWN = -1;

    private SimUtils() {
    }

    public static boolean hasReadPhoneStatePermission(Context context) {
        return context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE)
                == PackageManager.PERMISSION_GRANTED;
    }

    public static List<SimInfo> getActiveSims(Context context) {
        List<SimInfo> result = new ArrayList<>();
        if (!hasReadPhoneStatePermission(context)) {
            return result;
        }
        SubscriptionManager manager = context.getSystemService(SubscriptionManager.class);
        if (manager == null) {
            return result;
        }
        try {
            List<SubscriptionInfo> list = manager.getActiveSubscriptionInfoList();
            if (list == null) {
                return result;
            }
            for (SubscriptionInfo info : list) {
                result.add(fromSubscriptionInfo(info));
            }
            result.sort(Comparator.comparingInt(sim -> sim.slotIndex));
        } catch (SecurityException ignored) {
            return new ArrayList<>();
        }
        return result;
    }

    public static SimInfo resolveSimFromSmsIntent(Context context, Intent intent) {
        if (intent == null) {
            return new SimInfo(SLOT_UNKNOWN, SubscriptionManager.INVALID_SUBSCRIPTION_ID, "");
        }

        int subId = intent.getIntExtra(
                SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX,
                SubscriptionManager.INVALID_SUBSCRIPTION_ID);
        if (subId == SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            subId = intent.getIntExtra("subscription", SubscriptionManager.INVALID_SUBSCRIPTION_ID);
        }

        int slotIndex = extractSlotExtra(intent);
        String displayName = "";

        if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID
                && hasReadPhoneStatePermission(context)) {
            SubscriptionManager manager = context.getSystemService(SubscriptionManager.class);
            if (manager != null) {
                try {
                    SubscriptionInfo info = manager.getActiveSubscriptionInfo(subId);
                    if (info != null) {
                        if (info.getSimSlotIndex() >= 0) {
                            slotIndex = info.getSimSlotIndex();
                        }
                        displayName = extractDisplayName(info);
                    }
                } catch (SecurityException ignored) {
                    // Fall back to slot extras from the broadcast intent.
                }
            }
        }

        return new SimInfo(slotIndex, subId, displayName);
    }

    public static String formatSimLabel(Context context, SimInfo sim) {
        if (sim == null || sim.slotIndex < 0) {
            return context.getString(R.string.unknown_sim);
        }
        String base = context.getString(R.string.sim_slot_label, sim.slotIndex + 1);
        if (!TextUtils.isEmpty(sim.displayName)) {
            return base + " (" + sim.displayName + ")";
        }
        return base;
    }

    private static int extractSlotExtra(Intent intent) {
        String[] keys = {"slot", "phone", "simId", "android.telephony.extra.SLOT_INDEX"};
        for (String key : keys) {
            int value = intent.getIntExtra(key, SLOT_UNKNOWN);
            if (value >= 0) {
                return value;
            }
        }
        return SLOT_UNKNOWN;
    }

    private static SimInfo fromSubscriptionInfo(SubscriptionInfo info) {
        return new SimInfo(
                info.getSimSlotIndex(),
                info.getSubscriptionId(),
                extractDisplayName(info));
    }

    private static String extractDisplayName(SubscriptionInfo info) {
        CharSequence display = info.getDisplayName();
        if (display != null && display.length() > 0) {
            return display.toString().trim();
        }
        CharSequence carrier = info.getCarrierName();
        if (carrier != null && carrier.length() > 0) {
            return carrier.toString().trim();
        }
        return "";
    }

    public static final class SimInfo {
        public final int slotIndex;
        public final int subscriptionId;
        public final String displayName;

        public SimInfo(int slotIndex, int subscriptionId, String displayName) {
            this.slotIndex = slotIndex;
            this.subscriptionId = subscriptionId;
            this.displayName = displayName == null ? "" : displayName;
        }
    }
}
