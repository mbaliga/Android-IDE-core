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

# ---- Wave 4 (H06/H07): storage, application and update messages ----
# Each test opens its own session, so its first command after the version check has ID 2.
from flipper_pb2 import ERROR_STORAGE_NOT_EXIST, ERROR_STORAGE_EXIST, ERROR_APP_SYSTEM_LOCKED

FAP = "/ext/apps/Tools/fonebrew_reference.fap"
STAGE = FAP + ".fbstage"
vector("stat_request", Main(command_id=2, storage_stat_request={"path": FAP}))
vector("stat_response", Main(command_id=2, storage_stat_response={"file": {"type": 0, "size": 1234}}))
vector("stat_dir_response", Main(command_id=2, storage_stat_response={"file": {"type": 1}}))
vector("stat_missing", Main(command_id=2, command_status=ERROR_STORAGE_NOT_EXIST, empty={}))
vector("mkdir_request", Main(command_id=2, storage_mkdir_request={"path": "/ext/apps/Tools"}))
vector("mkdir_exists", Main(command_id=2, command_status=ERROR_STORAGE_EXIST, empty={}))
payload = bytes(i % 251 for i in range(1100))
vector("write_c1", Main(command_id=2, has_next=True, storage_write_request={"path": STAGE, "file": {"data": payload[:512]}}))
vector("write_c2", Main(command_id=2, has_next=True, storage_write_request={"path": STAGE, "file": {"data": payload[512:1024]}}))
vector("write_c3", Main(command_id=2, storage_write_request={"path": STAGE, "file": {"data": payload[1024:]}}))
vector("write_ok", Main(command_id=2, empty={}))
vector("md5_request", Main(command_id=3, storage_md5sum_request={"path": STAGE}))
vector("md5_response", Main(command_id=3, storage_md5sum_response={"md5sum": "0123456789abcdef0123456789abcdef"}))
vector("rename_request", Main(command_id=4, storage_rename_request={"old_path": STAGE, "new_path": FAP}))
vector("rename_ok", Main(command_id=4, empty={}))
vector("delete_request", Main(command_id=5, storage_delete_request={"path": "/ext/update/pkg", "recursive": True}))
vector("delete_ok", Main(command_id=5, empty={}))
vector("write_empty_request", Main(command_id=2, storage_write_request={"path": STAGE, "file": {}}))
vector("write_empty_ok", Main(command_id=2, empty={}))
vector("app_start_request", Main(command_id=2, app_start_request={"name": FAP}))
vector("app_start_ok", Main(command_id=2, empty={}))
vector("app_system_locked", Main(command_id=2, command_status=ERROR_APP_SYSTEM_LOCKED, empty={}))
vector("app_locked_request", Main(command_id=3, app_lock_status_request={}))
vector("app_locked_response", Main(command_id=3, app_lock_status_response={"locked": True}))
vector("app_exit_request", Main(command_id=4, app_exit_request={}))
vector("app_exit_ok", Main(command_id=4, empty={}))
vector("app_error_request", Main(command_id=5, app_get_error_request={}))
vector("app_error_response", Main(command_id=5, app_get_error_response={"code": 3, "text": "bad thing"}))
vector("update_request", Main(command_id=2, system_update_request={"update_manifest": "/ext/update/f7-update-1.5.1/update.fuf"}))
vector("update_ok", Main(command_id=2, system_update_response={"code": 0}))
vector("update_stage_missing", Main(command_id=2, system_update_response={"code": 4}))
