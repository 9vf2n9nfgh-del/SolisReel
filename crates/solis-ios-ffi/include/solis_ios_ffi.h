#ifndef SOLIS_IOS_FFI_H
#define SOLIS_IOS_FFI_H

#ifdef __cplusplus
extern "C" {
#endif

char* solis_ios_init(const char* store_path);
char* solis_ios_call(const char* method, const char* payload_json);
void solis_ios_free_string(char* ptr);

#ifdef __cplusplus
}
#endif

#endif /* SOLIS_IOS_FFI_H */
