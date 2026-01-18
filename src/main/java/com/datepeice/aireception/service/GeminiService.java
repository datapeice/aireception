package com.datepeice.aireception.service;

import com.datepeice.aireception.model.ChatHistory;
import com.datepeice.aireception.repository.ChatHistoryRepository;
import jakarta.annotation.PostConstruct;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.StreamingChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.StreamUtils;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;

import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

@Service
public class GeminiService {
    public GeminiService(StreamingChatModel streamingChatModel,
                         @Lazy TelegramReceptionBot telegramReceptionBot,
                         ChatHistoryRepository chatHistoryRepository,
                         BookingService bookingService) {
        this.streamingChatModel = streamingChatModel;
        this.telegramReceptionBot = telegramReceptionBot;
        this.chatHistoryRepository = chatHistoryRepository;
        this.bookingService = bookingService;
    }


    private final StreamingChatModel streamingChatModel;
    private final TelegramReceptionBot telegramReceptionBot;
    private final ChatHistoryRepository chatHistoryRepository;
    private final BookingService bookingService;
    private String systemMessageContent;

    // Removed @Value injection to strictly control loading order


    @PostConstruct
    public void init() throws IOException {
        InputStream is = null;
        try {
            is = new FileInputStream("config/knowledge_base.json");
        } catch (FileNotFoundException e) {
            try {
                is = new FileInputStream("knowledge_base.json");
            } catch (FileNotFoundException ex) {
                is = getClass().getResourceAsStream("/knowledge_base.json");
            }
        }

        if (is == null) {
            throw new IOException("Could not find knowledge_base.json in config/, current directory or classpath");
        }

        try (InputStream inputStream = is) {
            this.systemMessageContent = StreamUtils.copyToString(inputStream, StandardCharsets.UTF_8);
        }
    }

    @Async("geminiTaskExecutor")
    public void callApi(String userText, Long chatId) {
        chatHistoryRepository.save(new ChatHistory(chatId, userText, "user"));

        com.datepeice.aireception.model.User user = bookingService.getUser(chatId);
        List<com.datepeice.aireception.model.Booking> activeBookings = bookingService.getUserBookings(chatId);
        StringBuilder bookingsContext = new StringBuilder();
        if (!activeBookings.isEmpty()) {
            bookingsContext.append("\n[System Context: Active Bookings: ");
            for (com.datepeice.aireception.model.Booking b : activeBookings) {
                bookingsContext.append(String.format("{ID=%d, Date=%s %s, Type=%s}, ", b.getBookingId(), b.getBookingDate(), b.getBookingTime(), b.getBookingType()));
            }
            bookingsContext.append("]");
        }

        String contextInjection = "";
        if (user != null) {
            contextInjection = "\n[System Context: Known User Name: " + (user.getName() != null ? user.getName() : "Unknown") +
                    ", Phone: " + (user.getNumber() != null ? user.getNumber() : "Unknown") + "]" + bookingsContext.toString();
        } else {
            contextInjection = bookingsContext.toString();
        }

        String currentDateTime = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("EEEE, dd.MM.yyyy HH:mm", java.util.Locale.forLanguageTag("ru")));
        String systemInstruction = this.systemMessageContent
                + "\n[System: СЕГОДНЯ: " + currentDateTime + ". Все расчеты дат (завтра, послезавтра) веди от этой даты]. "
                + "Context: " + contextInjection;

        List<Message> messagesToSend = new ArrayList<>();
        messagesToSend.add(new SystemMessage(systemInstruction));
        messagesToSend.addAll(getLastMessagesFromDb(chatId));

        Prompt prompt = new Prompt(messagesToSend);

        StringBuilder fullResponse = new StringBuilder();
        AtomicInteger messageId = new AtomicInteger(0);
        long[] lastUpdateTime = {System.currentTimeMillis()};

        streamingChatModel.stream(prompt).subscribe(
                chatResponse -> {
                    String chunk = chatResponse.getResult().getOutput().getText();
                    if (chunk != null) {
                        fullResponse.append(chunk);

                        String formattedText = fullResponse.toString();

                        if (messageId.get() == 0) {
                            Integer sentId = sendInitialMessage(chatId, formattedText);
                            if (sentId != null) messageId.set(sentId);
                        } else {
                            long now = System.currentTimeMillis();
                            if (now - lastUpdateTime[0] > 800) {
                                String cleanText = formattedText.replaceAll("\\[.*?]", "").trim();
                                if(!cleanText.isEmpty())
                                    updateMessage(chatId, messageId.get(), cleanText, null, false);
                                lastUpdateTime[0] = now;
                            }
                        }
                    }
                },
                error -> {
                    System.err.println("Ошибка: " + error.getMessage());
                    String errorMessage = "Произошла ошибка. Попробуйте позже.";
                    if (error.getMessage() != null && (error.getMessage().contains("429") || error.getMessage().contains("Too Many Requests"))) {
                        errorMessage = "Извините, сейчас высокая нагрузка. Пожалуйста, повторите запрос через минуту.";
                    }
                    telegramReceptionBot.sendMessage(errorMessage, chatId);
                },
                () -> {
                    String finalAnswerRaw = fullResponse.toString();

                    org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup keyboard = processTags(chatId, finalAnswerRaw);
                    String cleanedText = finalAnswerRaw.replaceAll("\\[CHECK_SLOTS.*?]", "")
                            .replaceAll("\\[SAVE_NAME:.*?]", "")
                            .replaceAll("\\[SAVE_PHONE:.*?]", "")
                            .replaceAll("\\[REQUEST_PHONE.*?]", "")
                            .replaceAll("\\[CANCEL_BOOKING:.*?]", "")
                            .replaceAll("\\[BOOK_SLOT:.*?]", "").trim();

                    String finalAnswerFormatted = formatForTelegram(cleanedText);

                    if (messageId.get() != 0) {
                        updateMessage(chatId, messageId.get(), finalAnswerFormatted, keyboard, true);
                    } else {
                        sendInitialMessage(chatId, finalAnswerFormatted);
                    }

                    chatHistoryRepository.save(new ChatHistory(chatId, finalAnswerRaw, "assistant"));
                    System.out.println("Диалог завершен.");
                }
        );
    }

    private org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup processTags(Long chatId, String text) {
        if (text.contains("[REQUEST_PHONE]")) {
            telegramReceptionBot.requestContact(chatId);
        }

        java.util.regex.Matcher checkSlotsMatcher = java.util.regex.Pattern.compile("\\[CHECK_SLOTS(?::\\s*(.*?))?]").matcher(text);
        if (checkSlotsMatcher.find()) {
            String serviceType = checkSlotsMatcher.group(1);
            if (serviceType == null) serviceType = "haircut_men";

            List<String> slots = bookingService.getAvailableSlots(serviceType.trim());
            List<String> labels = new ArrayList<>();
            List<String> callbacks = new ArrayList<>();

            for (String slot : slots) {
                labels.add(slot);
                callbacks.add("BOOK:" + slot + "|" + serviceType.trim());
            }

            org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup markup = new org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup();
            List<List<org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton>> rows = new ArrayList<>();
            for (int i = 0; i < labels.size(); i++) {
                var button = new org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton();
                button.setText(labels.get(i));
                button.setCallbackData(callbacks.get(i));
                List<org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton> row = new ArrayList<>();
                row.add(button);
                rows.add(row);
            }
            markup.setKeyboard(rows);
            return markup;
        }

        java.util.regex.Matcher nameMatcher = java.util.regex.Pattern.compile("\\[SAVE_NAME:(.*?)]").matcher(text);
        if (nameMatcher.find()) {
            bookingService.saveUser(chatId, nameMatcher.group(1).trim(), null);
        }

        java.util.regex.Matcher phoneMatcher = java.util.regex.Pattern.compile("\\[SAVE_PHONE:(.*?)]").matcher(text);
        if (phoneMatcher.find()) {
            bookingService.saveUser(chatId, null, phoneMatcher.group(1).trim());
        }

        java.util.regex.Matcher bookMatcher = java.util.regex.Pattern.compile("\\[BOOK_SLOT:(.*?)]").matcher(text);
        if (bookMatcher.find()) {
             String details = bookMatcher.group(1).trim();
             String[] parts = details.split("\\s+");
             if (parts.length >= 3) {
                 String dateTime = parts[0] + " " + parts[1];
                 String service = parts[2];
                 com.datepeice.aireception.model.Booking b = bookingService.createBooking(chatId, dateTime, service);
                 if (b == null) {
                     String errorMsg = "К сожалению, это время (" + dateTime + ") занято или недоступно. Вот ближайшие свободные окна:";

                     // I see you @datapeice
                     List<String> slots = bookingService.getAvailableSlots(service);
                     org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup markup = new org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup();
                     List<List<org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton>> rows = new ArrayList<>();

                     for (String slot : slots) {
                         var button = new org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton();
                         button.setText(slot);
                         button.setCallbackData("BOOK:" + slot + "|" + service);
                         List<org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton> row = new ArrayList<>();
                         row.add(button);
                         rows.add(row);
                     }
                     markup.setKeyboard(rows);

                     telegramReceptionBot.sendMessage(errorMsg, chatId, markup);

                     chatHistoryRepository.save(new ChatHistory(chatId, "[System Error: Booking Failed - Slots Offered]", "user"));
                     chatHistoryRepository.save(new ChatHistory(chatId, errorMsg, "assistant"));
                 }
             } else if (parts.length == 2) {
                 com.datepeice.aireception.model.Booking b = bookingService.createBooking(chatId, details, "combos"); // Fallback
                 if (b == null) {
                    String errorMsg = "К сожалению, это время (" + details + ") недоступно.";
                    telegramReceptionBot.sendMessage(errorMsg, chatId);
                    chatHistoryRepository.save(new ChatHistory(chatId, errorMsg, "assistant"));
                 }
             }
        }

        java.util.regex.Matcher cancelMatcher = java.util.regex.Pattern.compile("\\[CANCEL_BOOKING:(.*?)]").matcher(text);
        if (cancelMatcher.find()) {
            String bookingIdStr = cancelMatcher.group(1).trim();
            try {
                Long bookingId = Long.parseLong(bookingIdStr);
                bookingService.cancelBooking(bookingId);
            } catch (NumberFormatException e) {
                System.err.println("Invalid booking ID for cancellation: " + bookingIdStr);
            }
        }

        return null;
    }

    private List<Message> getLastMessagesFromDb(Long chatId) {
        List<ChatHistory> historyEntities = chatHistoryRepository.findByChatIdOrderByTimestampDesc(
                chatId, PageRequest.of(0, 10)
        );
        Collections.reverse(historyEntities);
        List<Message> aiMessages = new ArrayList<>();
        for (ChatHistory h : historyEntities) {
            aiMessages.add("user".equals(h.getRole()) ? new UserMessage(h.getContent()) : new AssistantMessage(h.getContent()));
        }
        return aiMessages;
    }

    private Integer sendInitialMessage(Long chatId, String text) {
        SendMessage sendMessage = new SendMessage();
        sendMessage.setChatId(chatId);
        sendMessage.setText(text.isEmpty() ? "..." : text);
        try {
            return telegramReceptionBot.execute(sendMessage).getMessageId();
        } catch (TelegramApiException e) {
            e.printStackTrace();
            return null;
        }
    }

    private void updateMessage(Long chatId, Integer messageId, String text, org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup keyboard, boolean useMarkdown) {
        if (text == null || text.isEmpty()) return;
        EditMessageText editMessage = new EditMessageText();
        editMessage.setChatId(chatId);
        editMessage.setMessageId(messageId);
        editMessage.setText(text);

        if (keyboard != null) {
            editMessage.setReplyMarkup(keyboard);
        }

        if (useMarkdown) {
            editMessage.setParseMode("Markdown");
        }

        try {
            telegramReceptionBot.execute(editMessage);
        } catch (TelegramApiException e) {
             if (useMarkdown) {
                 editMessage.setParseMode(null);
                 try {
                    telegramReceptionBot.execute(editMessage);
                 } catch (TelegramApiException ex) { ex.printStackTrace(); }
             } else {
                 e.printStackTrace();
             }
        }
    }

    private String formatForTelegram(String text) {
        if (text == null) return "";
        String formatted = text.replace("**", "*");

        return formatted.replace("_", "-");
    }
}
