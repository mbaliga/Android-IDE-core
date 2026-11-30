# Flipper USB identity fixtures

The `device-info-f7.txt` CLI fixture is synthetic. Its field names and final field order come from official firmware `1.5.1` (`9e810dc399e027e48ce07751df72168abbb19065`). It contains only a placeholder UID to test that public metadata does not include raw identifiers.

- [CDC descriptors](https://github.com/flipperdevices/flipperzero-firmware/blob/9e810dc399e027e48ce07751df72168abbb19065/targets/f7/furi_hal/furi_hal_usb_cdc.c)
- [CLI device info output](https://github.com/flipperdevices/flipperzero-firmware/blob/9e810dc399e027e48ce07751df72168abbb19065/applications/services/cli/cli_main_commands.c)
- [Device info fields](https://github.com/flipperdevices/flipperzero-firmware/blob/9e810dc399e027e48ce07751df72168abbb19065/targets/f7/furi_hal/furi_hal_info.c)
- [Firmware API 88.2](https://github.com/flipperdevices/flipperzero-firmware/blob/9e810dc399e027e48ce07751df72168abbb19065/targets/f7/api_symbols.csv)
