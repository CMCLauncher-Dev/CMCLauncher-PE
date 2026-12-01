/**
 * @file osmesa_loader.h
 * @brief Extern declarations for the dynamically resolved OSMesa/GL entry points
 *        动态解析的 OSMesa/GL 入口点的外部声明
 */
#ifndef POJAVLAUNCHER_OSMESA_LOADER_H
#define POJAVLAUNCHER_OSMESA_LOADER_H

#include <GL/osmesa.h>

// Extern function pointers for the OSMesa/GL entry points (defined in osmesa_loader.c)
// OSMesa/GL 入口点的外部函数指针（定义于 osmesa_loader.c）
extern GLboolean (*OSMesaMakeCurrent_p) (OSMesaContext ctx, void *buffer, GLenum type,
                                         GLsizei width, GLsizei height);
extern OSMesaContext (*OSMesaGetCurrentContext_p) (void);
extern OSMesaContext  (*OSMesaCreateContext_p) (GLenum format, OSMesaContext sharelist);
extern void (*OSMesaDestroyContext_p) (OSMesaContext ctx);
extern void (*OSMesaFlushFrontbuffer_p) ();
extern void (*OSMesaPixelStore_p) ( GLint pname, GLint value );
extern GLubyte* (*glGetString_p) (GLenum name);
extern void (*glFinish_p) (void);
extern void (*glClearColor_p) (GLclampf red, GLclampf green, GLclampf blue, GLclampf alpha);
extern void (*glClear_p) (GLbitfield mask);
extern void (*glReadPixels_p) (GLint x, GLint y, GLsizei width, GLsizei height, GLenum format, GLenum type, void * data);
extern void (*glReadBuffer_p) (GLenum mode);
extern void* (*OSMesaGetProcAddress_p)(const char* funcName);

// Load the Mesa library and resolve all OSMesa/GL entry points
// 加载 Mesa 库并解析所有 OSMesa/GL 入口点
void dlsym_OSMesa();
#endif //POJAVLAUNCHER_OSMESA_LOADER_H
