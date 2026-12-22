# Rokid Style Govee

[![Buy Me a Coffee](https://cdn.buymeacoffee.com/buttons/v2/default-yellow.png)](https://buymeacoffee.com/goofoo)

Voice-controlled Govee light control for Rokid AI Glasses Style.

This Android/Kotlin port adapts the original Rokid Govee iOS companion into an audio-first standalone app. It polls the Govee OpenAPI, listens for light commands, sends device control calls, and speaks confirmations.

## Features

- Govee OpenAPI client
- Voice commands for power, brightness, color, and color temperature
- Foreground microphone service
- Boot receiver for optional service restart
- Minimal settings for API key and polling interval

## Build

Open the folder in Android Studio and build the `app` module.

## Notes

Add your Govee API key in Settings before starting the service.
