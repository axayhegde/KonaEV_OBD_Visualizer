# Kona Trips privacy policy

Last updated: 30 November 2026

Kona Trips (Play package `dev.akki.konacluster`) is a trip and battery logger for the Hyundai Kona Electric. This page explains what the app does with your data.

## What the app collects

- **Location (precise).** While a trip is being recorded, the app records the GPS route so it can show the trip on a map. If you turn on automatic trips, this can happen while the app is in the background, during a drive only, with a notification showing.
- **Car data.** Through your Bluetooth OBD adapter the app reads battery level, energy use, speed, cell voltages, temperatures, tyre pressures and similar values from the car.
- **Your settings.** For example your car's Bluetooth device and your electricity price.

## Where it goes

All of this stays on your phone. The app has no accounts, no ads, no analytics and no server of its own. It does not sell or share your data.

The app does contact two outside services to work:
- **Map tiles** for trip maps are downloaded from OpenStreetMap tile servers. Like any web request, this tells the tile server which map area is being shown.
- **Place names** for trips (like "Indiranagar") come from Android's built-in Geocoder, which sends the trip's start and end points to Google's location service.

## Backups

Setup → Back up trips writes a zip file to your phone's Downloads folder. It contains your trip history, including GPS routes. It is only shared if you share it yourself.

## Deleting your data

Delete a trip in the app, or uninstall the app to delete everything it stored.

## Children

The app is meant for adult drivers and is not directed at children.

## Contact

Questions: open an issue at https://github.com/severanceParrot/KonaEV_OBD_Visualizer/issues
