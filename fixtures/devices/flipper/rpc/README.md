# Flipper protobuf protocol pin

Firmware 1.5.1 is commit `9e810dc399e027e48ce07751df72168abbb19065`. Its protobuf submodule is tag 0.25 and commit `1c84fa48919cbb71d1cc65236fc0ee36740e24c6`. The implementation uses the Main envelope and the System messages for ping, version and device info. StopSession is part of Main.

- [Main schema](https://github.com/flipperdevices/flipperzero-protobuf/blob/1c84fa48919cbb71d1cc65236fc0ee36740e24c6/flipper.proto)
- [System schema](https://github.com/flipperdevices/flipperzero-protobuf/blob/1c84fa48919cbb71d1cc65236fc0ee36740e24c6/system.proto)
- [qFlipper CLI transition](https://github.com/flipperdevices/qFlipper/blob/dev/backend/flipperzero/rpc/startrpcoperation.cpp)

The checked-in vectors were generated using the official schemas and `grpc_tools.protoc` from grpcio-tools 1.76.0. Compile the upstream `.proto` files to a temporary Python output directory, then put that directory on `PYTHONPATH` and run `generate_vectors.py` to regenerate `vectors.txt`. The Kotlin tests consume the checked-in file directly.
