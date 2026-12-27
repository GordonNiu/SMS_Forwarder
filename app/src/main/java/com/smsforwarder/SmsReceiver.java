package com.smsforwarder;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;
import android.telephony.SmsMessage;
import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public class SmsReceiver extends BroadcastReceiver {
    private static final ExecutorService executor = new ThreadPoolExecutor(
            1,
            2,
            30L,
            TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(64),
            new ThreadPoolExecutor.AbortPolicy());

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())
                || !SettingsStore.isForwardingEnabled(context)) {
            return;
        }

        SmsMessage[] messages = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (messages == null || messages.length == 0) {
            return;
        }

        String sender = messages[0].getOriginatingAddress();
        SimUtils.SimInfo simInfo = SimUtils.resolveSimFromSmsIntent(context, intent);
        StringBuilder body = new StringBuilder();
        for (SmsMessage message : messages) {
            String messagePart = message.getMessageBody();
            if (messagePart != null) {
                body.append(messagePart);
            }
        }

        Date receivedAt = new Date(System.currentTimeMillis());
        SimpleDateFormat timeFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault());
        StringBuilder smsText = new StringBuilder(context.getString(R.string.received_sms_title))
            .append("\n")
            .append(context.getString(R.string.sender_label))
            .append("：")
            .append(sender == null ? context.getString(R.string.unknown_sender) : sender);
        if (simInfo.slotIndex >= 0 || SettingsStore.isDualSimRoutingEnabled(context)) {
            smsText.append("\n")
                    .append(context.getString(R.string.sim_label))
                    .append("：")
                    .append(SimUtils.formatSimLabel(context, simInfo));
        }
        if (SettingsStore.isExtraTimezoneEnabled(context)) {
            String timezoneId = SettingsStore.getExtraTimezone(context);
            timeFormat.setTimeZone(TimeZone.getTimeZone(timezoneId));
            String extraTime = timeFormat.format(receivedAt);
            smsText.append("\n")
                    .append(TimezoneUtils.getTimeLabel(timezoneId))
                    .append("：")
                    .append(extraTime);
        }
        timeFormat.setTimeZone(TimeZone.getDefault());
        String localTime = timeFormat.format(receivedAt);
        smsText.append("\n")
                .append(context.getString(R.string.local_time_label))
            .append("：")
                .append(localTime)
            .append("\n")
                .append(context.getString(R.string.message_content_label))
            .append("：\n")
                .append(body);
        if (smsText.codePointCount(0, smsText.length()) > 3500) {
            int end = smsText.offsetByCodePoints(0, 3500);
            smsText.setLength(end);
            smsText.append(context.getString(R.string.message_truncated));
        }

        PendingResult pendingResult = goAsync();
        Context appContext = context.getApplicationContext();
        String finalSmsText = smsText.toString();
        int slotIndex = simInfo.slotIndex;
        try {
            executor.execute(() -> {
                try {
                    SettingsStore.TargetConfig target =
                            SettingsStore.resolveTargetForSlot(appContext, slotIndex);
                    if (!target.token.isEmpty() && !target.chatId.isEmpty()) {
                        TelegramClient.sendMessage(target.token, target.chatId, finalSmsText);
                    }
                } catch (Exception exception) {
                    Log.e("SmsForwarder", "Could not forward received SMS");
                } finally {
                    pendingResult.finish();
                }
            });
        } catch (RejectedExecutionException exception) {
            Log.w("SmsForwarder", "SMS forwarding queue is full, dropping message");
            pendingResult.finish();
        }
    }
}
