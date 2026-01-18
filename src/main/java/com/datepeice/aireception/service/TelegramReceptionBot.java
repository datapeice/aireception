package com.datepeice.aireception.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.bots.TelegramLongPollingBot;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.ReplyKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.KeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.KeyboardRow;
import com.datepeice.aireception.model.Booking;

import java.util.ArrayList;
import java.util.List;

@Component
public class TelegramReceptionBot extends TelegramLongPollingBot {
    TelegramReceptionBot(@Value("${bot.token}") String botToken, @Value("${bot.username}") String botUsername, GeminiService geminiService, BookingService bookingService) {
        super(botToken);
        this.botUsername = botUsername;
        this.botToken = botToken;
        this.geminiService = geminiService;
        this.bookingService = bookingService;
    }

    private final String botToken;
    private final String botUsername;
    private final GeminiService geminiService;
    private final BookingService bookingService;

    private static final java.util.Map<String, String> SERVICE_NAMES = java.util.Map.of(
        "haircut_men", "Мужская стрижка",
        "beard_trim", "Стрижка бороды",
        "complex_royal", "Комплекс 'Королевский'",
        "Consultation", "Консультация",
        "combos", "Комплекс"
    );

    @Override
    public void onUpdateReceived(org.telegram.telegrambots.meta.api.objects.Update update) {
        if (update.hasCallbackQuery()) {
            String callbackData = update.getCallbackQuery().getData();
            long chatId = update.getCallbackQuery().getMessage().getChatId();

            if (callbackData.startsWith("BOOK:")) {
                String payload = callbackData.substring(5);
                String[] parts = payload.split("\\|");
                String dateTime = parts[0];
                String serviceId = parts.length > 1 ? parts[1] : "Consultation";
                String serviceName = SERVICE_NAMES.getOrDefault(serviceId, serviceId);

                Booking booking = bookingService.createBooking(chatId, dateTime, serviceId);
                if (booking != null) {
                    sendMessage("✅ Вы успешно записаны на: " + dateTime + "\nУслуга: " + serviceName, chatId);
                } else {
                    sendMessage("❌ Извините, время " + dateTime + " уже занято. Пожалуйста, выберите другое время.", chatId);
                }
            } else if (callbackData.startsWith("CANCEL:")) {
                Long bookingId = Long.parseLong(callbackData.substring(7));
                bookingService.cancelBooking(bookingId);
                sendMessage("Запись отменена.", chatId);
            }
        } else if (update.hasMessage()) {
             if (update.getMessage().hasContact()) {
                 long chatId = update.getMessage().getChatId();
                 var contact = update.getMessage().getContact();
                 String phone = contact.getPhoneNumber();
                 String name = contact.getFirstName();
                 bookingService.saveUser(chatId, null, phone);
                 sendMessage("Спасибо! Ваш номер сохранен. Теперь мы можем продолжить запись.", chatId);
                 sendMainMenu(chatId);
                 return;
             }

             if (update.getMessage().hasText()) {
                String messageText = update.getMessage().getText();
                long chatId = update.getMessage().getChatId();

                if (messageText.equals("Мои записи")) {
                     List<Booking> bookings = bookingService.getUserBookings(chatId);
                     if (bookings.isEmpty()) {
                         sendMessage("У вас нет активных записей.", chatId);
                     } else {
                         for (Booking b : bookings) {
                             List<String> labels = java.util.Collections.singletonList("Отменить");
                             List<String> callbacks = java.util.Collections.singletonList("CANCEL:" + b.getBookingId());
                             sendInlineKeyboard(chatId, "Запись: " + b.getBookingDate() + " " + b.getBookingTime() + " (" + b.getBookingType() + ")", labels, callbacks);
                         }
                     }
                     return;
                }

                if(messageText.startsWith("/")) {
                    String command = messageText.split(" ")[0];
                    switch (command.toLowerCase()) {
                        case "/start":
                            sendMainMenu(chatId);
                            break;
                        default:
                            sendMessage("Unkown command", chatId);
                            break;
                    }
                } else {
                    geminiService.callApi(messageText, chatId);
                }
            }
        }
    }

    private void sendMainMenu(Long chatId) {
        SendMessage message = new SendMessage();
        message.setChatId(chatId.toString());
        message.setText("Добро пожаловать в BarberSpace! Чем могу помочь?");

        ReplyKeyboardMarkup keyboardMarkup = new ReplyKeyboardMarkup();
        List<KeyboardRow> keyboard = new ArrayList<>();
        KeyboardRow row = new KeyboardRow();
        row.add("Мои записи");
        keyboard.add(row);
        keyboardMarkup.setKeyboard(keyboard);
        keyboardMarkup.setResizeKeyboard(true);
        message.setReplyMarkup(keyboardMarkup);

        try {
            execute(message);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public String getBotToken() {
        return botToken;
    }

    @Override
    public String getBotUsername() {
        return botUsername;
    }

    public void sendMessage(String _message, Long chatId) {
        sendMessage(_message, chatId, null);
    }

    public void sendMessage(String _message, Long chatId, InlineKeyboardMarkup keyboard) {
        var message = new org.telegram.telegrambots.meta.api.methods.send.SendMessage();
        message.setChatId(chatId.toString());
        message.setText(_message);
        if (keyboard != null) {
            message.setReplyMarkup(keyboard);
        }
        try {
            execute(message);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public void sendInlineKeyboard(Long chatId, String text, List<String> buttonLabels, List<String> callbackData) {
        InlineKeyboardMarkup markup = new InlineKeyboardMarkup();
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();

        for (int i = 0; i < buttonLabels.size(); i++) {
            InlineKeyboardButton button = new InlineKeyboardButton();
            button.setText(buttonLabels.get(i));
            button.setCallbackData(callbackData.get(i));
            List<InlineKeyboardButton> row = new ArrayList<>();
            row.add(button);
            rows.add(row);
        }
        markup.setKeyboard(rows);
        sendMessage(text, chatId, markup);
    }

    public void requestContact(Long chatId) {
        SendMessage msg = new SendMessage();
        msg.setChatId(chatId.toString());
        msg.setText("Для завершения записи, пожалуйста, поделитесь номером телефона, нажав кнопку ниже.");

        ReplyKeyboardMarkup markup = new ReplyKeyboardMarkup();
        markup.setResizeKeyboard(true);
        markup.setOneTimeKeyboard(true);

        KeyboardRow row = new KeyboardRow();
        KeyboardButton button = new KeyboardButton("📱 Отправить номер телефона");
        button.setRequestContact(true);
        row.add(button);

        List<KeyboardRow> rows = new ArrayList<>();
        rows.add(row);
        markup.setKeyboard(rows);
        msg.setReplyMarkup(markup);

        try {
            execute(msg);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
