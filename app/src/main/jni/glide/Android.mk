LOCAL_PATH := $(call my-dir)
include $(CLEAR_VARS)
LOCAL_MODULE := moonmap_glide_trie
LOCAL_SRC_FILES := glide_trie.c
LOCAL_CFLAGS := -std=c11 -D_POSIX_C_SOURCE=200809L
include $(BUILD_SHARED_LIBRARY)
