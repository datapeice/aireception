# AI Reception Bot in Telegram

#### This project is an AI-powered reception bot designed for Telegram. The bot can interact with users, answer questions, book appointments, and provide information about services offered.

Writed in **Java** with **Spring Boot** framework and uses PostgreSQL for storing user preferences.

## Features
- Natural Language Processing (NLP) to understand user queries.
- Appointment booking system.
- Integration with external APIs **(Google Spreadsheets)** f or additional information.
- User preference storage in PostgreSQL.

## Usage in Telegram
- Search for the bot in Telegram using its username.
- Start a conversation by sending the `/start` command.
- Write human language messages to interact with the bot.
- You can ask questions, book appointments, or request information about services using natural language. For example: ```Book an appointment for next Monday at 10 AM.``` and he books it for you.
- In Google Spreadsheets, you can view and manage the appointments booked through the bot.

## Setup Instructions
1. Clone the repository:
2. Get Gemini API key from [Google Cloud Console](https://console.cloud.google.com/).
3. Get JSON of service account with access to Google Spreadsheets and rename to ```google-service.json``` and place in ```resources``` folder.
4. Create a Telegram bot and get the bot token by talking to [BotFather](https://core.telegram.org/bots#6-botfather).
5. Set up environment variables in .env file:
    - `BOT_TOKEN`: Your Telegram bot token. 
    - `BOT_USERNAME`: Your Bot's username.
    - `SPRING_AI_OPENAI_API_KEY`: Your Gemini API key.
    - `SPRING_AI_OPENAI_CHAT_COMPLETIONS_PATH`: /chat/completions
    - `SPRING_AI_OPENAI_CHAT_OPTIONS_MODEL`: model (gemini-3-pro-preview)
    - `SPRING_AI_OPENAI_BASE_URL`: https://generativelanguage.googleapis.com/v1beta/open
    - `POSTGRES_HOST`: PostgreSQL host (e.g., localhost).
    - `POSTGRES_PORT`: PostgreSQL port (e.g., 5432).
    - `POSTGRES_USER`: PostgreSQL username.
    - `POSTGRES_PASSWORD`: PostgreSQL password.
    - `POSTGRES_DB`: PostgreSQL database name.
    - `SPRING_DATASOURCE_URL`: JDBC URL for PostgreSQL (e.g., jdbc:postgresql://localhost:5432/yourdb).
    - `SPREADSHEET_ID`: Your Google Spreadsheet ID for storing appointments.

6. Build and run the application using Docker:
   ```bash
   docker compose up -d --build
   ```
7. Interact with your bot on Telegram!

Developed by @datapeice <3