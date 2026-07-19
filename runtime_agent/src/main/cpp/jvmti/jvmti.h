// Minimal JVMTI header for Android/ART.
//
// The Android NDK does not bundle jvmti.h. This header provides the
// subset of JVMTI 1.2 types, constants, and function declarations
// needed by the Falcompose HotReload Agent.
//
// Layout: jvmtiEnv contains a single pointer to a jvmtiFunctionTable.
// All calls use: env->functions->FunctionName(env, args...).
// This matches both the OpenJDK and ART convention.

#ifndef RUNTIME_AGENT_JVMTI_JVMTI_H_
#define RUNTIME_AGENT_JVMTI_JVMTI_H_

#include <jni.h>

#ifdef __cplusplus
extern "C" {
#endif

// =========================================================================
// JVMTI Version
// =========================================================================
#define JVMTI_VERSION_1_2 0x30010200

// =========================================================================
// JVMTI Error Codes
// =========================================================================
typedef jint jvmtiError;

#define JVMTI_ERROR_NONE                                       0
#define JVMTI_ERROR_INVALID_THREAD                            10
#define JVMTI_ERROR_INVALID_THREAD_GROUP                      11
#define JVMTI_ERROR_INVALID_PRIORITY                          12
#define JVMTI_ERROR_THREAD_NOT_SUSPENDED                      13
#define JVMTI_ERROR_THREAD_SUSPENDED                          14
#define JVMTI_ERROR_THREAD_NOT_ALIVE                          15
#define JVMTI_ERROR_INVALID_OBJECT                            20
#define JVMTI_ERROR_INVALID_CLASS                             21
#define JVMTI_ERROR_CLASS_NOT_PREPARED                        22
#define JVMTI_ERROR_INVALID_METHODID                          23
#define JVMTI_ERROR_INVALID_LOCATION                          24
#define JVMTI_ERROR_INVALID_FIELDID                           25
#define JVMTI_ERROR_NO_MORE_FRAMES                            31
#define JVMTI_ERROR_OPAQUE_FRAME                              32
#define JVMTI_ERROR_TYPE_MISMATCH                             34
#define JVMTI_ERROR_INVALID_SLOT                              35
#define JVMTI_ERROR_DUPLICATE                                 40
#define JVMTI_ERROR_NOT_FOUND                                 41
#define JVMTI_ERROR_INVALID_MONITOR                           50
#define JVMTI_ERROR_NOT_MONITOR_OWNER                         51
#define JVMTI_ERROR_INTERRUPT                                 52
#define JVMTI_ERROR_INVALID_CLASS_FORMAT                      60
#define JVMTI_ERROR_CIRCULAR_CLASS_DEFINITION                 61
#define JVMTI_ERROR_FAILS_VERIFICATION                        62
#define JVMTI_ERROR_UNSUPPORTED_REDEFINITION_METHOD_ADDED     63
#define JVMTI_ERROR_UNSUPPORTED_REDEFINITION_SCHEMA_CHANGED   64
#define JVMTI_ERROR_INVALID_TYPESTATE                         65
#define JVMTI_ERROR_UNSUPPORTED_REDEFINITION_HIERARCHY_CHANGED 66
#define JVMTI_ERROR_UNSUPPORTED_REDEFINITION_METHOD_DELETED   67
#define JVMTI_ERROR_UNSUPPORTED_VERSION                       68
#define JVMTI_ERROR_NAMES_DONT_MATCH                          69
#define JVMTI_ERROR_UNSUPPORTED_REDEFINITION_CLASS_MODIFIERS_CHANGED 70
#define JVMTI_ERROR_UNSUPPORTED_REDEFINITION_METHOD_MODIFIERS_CHANGED 71
#define JVMTI_ERROR_UNSUPPORTED_REDEFINITION_CLASS_ATTRIBUTE_CHANGED  72
#define JVMTI_ERROR_UNMODIFIABLE_CLASS                        79
#define JVMTI_ERROR_NOT_AVAILABLE                             98
#define JVMTI_ERROR_MUST_POSSESS_CAPABILITY                   99
#define JVMTI_ERROR_NULL_POINTER                             100
#define JVMTI_ERROR_ABSENT_INFORMATION                       101
#define JVMTI_ERROR_INVALID_EVENT_TYPE                       102
#define JVMTI_ERROR_ILLEGAL_ARGUMENT                         103
#define JVMTI_ERROR_OUT_OF_MEMORY                            110
#define JVMTI_ERROR_ACCESS_DENIED                            111
#define JVMTI_ERROR_WRONG_PHASE                              112
#define JVMTI_ERROR_INTERNAL                                 113
#define JVMTI_ERROR_UNATTACHED_THREAD                        115
#define JVMTI_ERROR_INVALID_ENVIRONMENT                      116

// =========================================================================
// JVMTI Capabilities
// =========================================================================
typedef struct {
    unsigned int can_tag_objects : 1;
    unsigned int can_generate_field_modification_events : 1;
    unsigned int can_generate_field_access_events : 1;
    unsigned int can_get_bytecodes : 1;
    unsigned int can_get_synthetic_attribute : 1;
    unsigned int can_get_owned_monitor_info : 1;
    unsigned int can_get_current_contended_monitor : 1;
    unsigned int can_get_monitor_info : 1;
    unsigned int can_pop_frame : 1;
    unsigned int can_redefine_classes : 1;
    unsigned int can_signal_thread : 1;
    unsigned int can_get_source_file_name : 1;
    unsigned int can_get_line_numbers : 1;
    unsigned int can_get_source_debug_extension : 1;
    unsigned int can_access_local_variables : 1;
    unsigned int can_maintain_original_method_order : 1;
    unsigned int can_generate_single_step_events : 1;
    unsigned int can_generate_exception_events : 1;
    unsigned int can_generate_frame_pop_events : 1;
    unsigned int can_generate_breakpoint_events : 1;
    unsigned int can_suspend : 1;
    unsigned int can_redefine_any_class : 1;
    unsigned int can_get_current_thread_cpu_time : 1;
    unsigned int can_get_thread_cpu_time : 1;
    unsigned int can_generate_method_entry_events : 1;
    unsigned int can_generate_method_exit_events : 1;
    unsigned int can_generate_all_class_hook_events : 1;
    unsigned int can_generate_compiled_method_load_events : 1;
    unsigned int can_generate_monitor_events : 1;
    unsigned int can_generate_vm_object_alloc_events : 1;
    unsigned int can_generate_native_method_bind_events : 1;
    unsigned int can_generate_garbage_collection_events : 1;
    unsigned int can_generate_object_free_events : 1;
    unsigned int can_force_early_return : 1;
    unsigned int can_get_owned_monitor_stack_depth_info : 1;
    unsigned int can_get_constant_pool : 1;
    unsigned int can_set_native_method_prefix : 1;
    unsigned int can_retransform_classes : 1;
    unsigned int can_retransform_any_class : 1;
    unsigned int can_generate_resource_exhaustion_heap_events : 1;
    unsigned int can_generate_resource_exhaustion_threads_events : 1;
    unsigned int can_generate_early_vmstart : 1;
    unsigned int can_generate_early_class_hook_events : 1;
    unsigned int can_generate_sampled_object_alloc_events : 1;
    unsigned int : 4;
    unsigned int : 16;
    unsigned int : 16;
    unsigned int : 16;
} jvmtiCapabilities;

// =========================================================================
// JVMTI Class Definition (for RedefineClasses)
// =========================================================================
typedef struct {
    jclass klass;
    jint class_byte_count;
    const unsigned char* class_bytes;
} jvmtiClassDefinition;

// =========================================================================
// Forward declarations
// =========================================================================
struct _jvmtiEnv;
typedef struct _jvmtiEnv jvmtiEnv;

struct _jvmtiFunctionTable;
typedef struct _jvmtiFunctionTable jvmtiFunctionTable;

// =========================================================================
// Function pointer types (OpenJDK convention: first arg is jvmtiEnv*)
// =========================================================================
typedef jvmtiError (*jvmtiGetVersionNumber_t)(jvmtiEnv* env, jint* major, jint* minor);
typedef jvmtiError (*jvmtiGetCapabilities_t)(jvmtiEnv* env, jvmtiCapabilities* caps);
typedef jvmtiError (*jvmtiAddCapabilities_t)(jvmtiEnv* env, const jvmtiCapabilities* caps);
typedef jvmtiError (*jvmtiRedefineClasses_t)(jvmtiEnv* env, jint class_count,
    const jvmtiClassDefinition* class_definitions);

// =========================================================================
// The function table — MUST match ART's layout exactly.
//
// Order: OpenJDK jvmtiInterface_1_ struct order.
// 3 reserved slots, then function pointers in spec order.
// Every slot must be present with correct type; unused slots are void*.
// =========================================================================
struct _jvmtiFunctionTable {
    // Reserved slots 0–2
    void* _reserved0;
    void* _reserved1;
    void* _reserved2;

    // Slot 3: SetEventNotificationMode
    void* SetEventNotificationMode;
    // Slots 4–47: GetThreadInfo through GetPhase (44 slots)
    void* _slots_4_47[44];
    // Slot 48: GetVersionNumber
    jvmtiGetVersionNumber_t GetVersionNumber;
    // Slots 49–55: GetErrorName through GetClassLoaderClasses (7 slots)
    void* _slots_49_55[7];
    // Slot 56: GetCapabilities
    jvmtiGetCapabilities_t GetCapabilities;
    // Slot 57: AddCapabilities
    jvmtiAddCapabilities_t AddCapabilities;
    // Slots 58–149: RelinquishCapabilities through GetClassVersionNumbers (92 slots)
    void* _slots_58_149[92];
    // Slot 150: RedefineClasses
    jvmtiRedefineClasses_t RedefineClasses;
};

// =========================================================================
// jvmtiEnv — matches OpenJDK and ART layout.
// Contains a single pointer to the function table at offset 0.
// =========================================================================
struct _jvmtiEnv {
    const jvmtiFunctionTable* functions;
};

#ifdef __cplusplus
}
#endif

#endif  // RUNTIME_AGENT_JVMTI_JVMTI_H_
