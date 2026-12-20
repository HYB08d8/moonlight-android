/* ITrie ABI: https://gitlab.futo.org/keyboard/swipe-library
 * MoonMap dictionary adapter. GPL-3.0.
 */
#include <jni.h>
#include <stdint.h>
#include <stdbool.h>
#include <stdlib.h>
#include <string.h>
typedef uint32_t Id;
typedef struct {
    int (*num_chars)(void*);
    Id (*root)(void*);
    int (*get_char_idx)(void*,Id);
    uint32_t (*get_child_count)(void*,Id);
    Id (*get_child)(void*,Id,uint32_t);
    bool (*is_word)(void*,Id);
    float (*get_log_frequency)(void*,Id);
    uint16_t (*get_depth)(void*,Id);
    const char* (*get_word)(void*,Id);
    void (*end_search)(void*);
} VTable;
typedef struct {void* userdata;const VTable* vtable;} ITrie;
typedef struct {Id children[26];int letter;uint16_t depth;int frequency;char* word;} Node;
typedef struct {ITrie iface;Node* nodes;size_t count,capacity;} Dictionary;
static int chars(void* d){(void)d;return 26;}
static Id root(void* d){(void)d;return 0;}
static Node* node(void* d,Id i){return &((Dictionary*)d)->nodes[i];}
static int letter(void* d,Id i){return node(d,i)->letter;}
static uint32_t childCount(void* d,Id i){uint32_t n=0;for(int k=0;k<26;k++)if(node(d,i)->children[k])n++;return n;}
static Id child(void* d,Id i,uint32_t j){for(int k=0;k<26;k++){Id c=node(d,i)->children[k];if(c&&j--==0)return c;}return 0;}
static bool isWord(void* d,Id i){return node(d,i)->word!=NULL;}
static float freq(void* d,Id i){return (float)node(d,i)->frequency;}
static uint16_t depth(void* d,Id i){return node(d,i)->depth;}
static const char* word(void* d,Id i){const char* s=node(d,i)->word;return s?s:"";}
static void end(void* d){(void)d;}
static const VTable table={chars,root,letter,childCount,child,isWord,freq,depth,word,end};
static void destroy(Dictionary* d){if(!d)return;for(size_t i=0;i<d->count;i++)free(d->nodes[i].word);free(d->nodes);free(d);}
static Id append(Dictionary* d,int ch,uint16_t dep){
    if(d->count==d->capacity){size_t cap=d->capacity?d->capacity*2:1024;Node* p=realloc(d->nodes,cap*sizeof(Node));if(!p)return UINT32_MAX;d->nodes=p;d->capacity=cap;}
    Id i=(Id)d->count++;memset(&d->nodes[i],0,sizeof(Node));d->nodes[i].letter=ch;d->nodes[i].depth=dep;return i;
}
static bool insert(Dictionary* d,const char* s,int weight){
    Id n=0;for(const char* p=s;*p;p++){int k=*p-'a';if(k<0||k>=26)return true;Id c=d->nodes[n].children[k];if(!c){c=append(d,k,d->nodes[n].depth+1);if(c==UINT32_MAX)return false;d->nodes[n].children[k]=c;}n=c;}
    if(n&&!d->nodes[n].word){d->nodes[n].word=strdup(s);if(!d->nodes[n].word)return false;}if(weight>d->nodes[n].frequency)d->nodes[n].frequency=weight;return true;
}
JNIEXPORT jlong JNICALL Java_com_limelight_GlideEngine_nativeCreate(JNIEnv* env,jclass clazz,jobjectArray words,jintArray weights){
    (void)clazz;Dictionary* d=calloc(1,sizeof(Dictionary));if(!d)return 0;d->iface.userdata=d;d->iface.vtable=&table;if(append(d,-1,0)==UINT32_MAX){destroy(d);return 0;}
    jsize n=(*env)->GetArrayLength(env,words);if(n!=(*env)->GetArrayLength(env,weights)){destroy(d);return 0;}
    for(jsize i=0;i<n;i++){jstring str=(jstring)(*env)->GetObjectArrayElement(env,words,i);if(!str){destroy(d);return 0;}
        const char* s=(*env)->GetStringUTFChars(env,str,0);jint w=0;(*env)->GetIntArrayRegion(env,weights,i,1,&w);
        bool ok=s&&insert(d,s,w);if(s)(*env)->ReleaseStringUTFChars(env,str,s);(*env)->DeleteLocalRef(env,str);if(!ok){destroy(d);return 0;}}
    return (jlong)(intptr_t)&d->iface;
}
JNIEXPORT void JNICALL Java_com_limelight_GlideEngine_nativeFree(JNIEnv* env,jclass clazz,jlong ptr){(void)env;(void)clazz;if(ptr)destroy((Dictionary*)((ITrie*)(intptr_t)ptr)->userdata);}
