"""Print framed wire vectors using Python modules compiled from the pinned .proto files."""
from flipper_pb2 import ERROR_BUSY, Main


def frame(message):
    payload = message.SerializeToString(deterministic=True)
    length = len(payload)
    prefix = bytearray()
    while length >= 128:
        prefix.append((length & 127) | 128)
        length >>= 7
    prefix.append(length)
    return (prefix + payload).hex()


def vector(name, message):
    print(name, frame(message))


vector("version_request", Main(command_id=1, system_protobuf_version_request={}))
vector("version_response", Main(command_id=1, system_protobuf_version_response={"minor": 25}))
vector("wrong_version", Main(command_id=1, system_protobuf_version_response={"minor": 24}))
ping = bytes(range(128))
vector("ping_request", Main(command_id=2, system_ping_request={"data": ping}))
vector("ping_response", Main(command_id=2, system_ping_response={"data": ping}))
vector("wrong_id", Main(command_id=3, system_ping_response={"data": ping}))
vector("info_request", Main(command_id=3, system_device_info_request={}))
vector(
    "info_first",
    Main(command_id=3, has_next=True, system_device_info_response={"key": "hardware_uid", "value": "fixture"}),
)
vector(
    "info_last",
    Main(command_id=3, system_device_info_response={"key": "firmware_version", "value": "1.5.1"}),
)
vector("busy", Main(command_id=2, command_status=ERROR_BUSY, empty={}))
vector("stop_request", Main(command_id=4, stop_session={}))
vector("stop_response", Main(command_id=4, empty={}))
