/**
 * @file seedmap.c
 * @brief Native implementation of the Minecraft seed map renderer
 *        Minecraft 种子地图渲染器的原生实现
 *
 * The renderer produces biome colours for a rectangular world region and,
 * separately, the structures that fall inside it. Biome generation is
 * inherently serial per column, so the work is split across CPU cores by
 * assigning independent row ranges to each worker. Structure search is
 * exposed as its own entry point so the Java layer can reuse a finished
 * biome raster and only refresh the markers.
 * 渲染器为一个矩形世界区域生成生物群系颜色，并单独产出该区域内的结构。
 * 生物群系生成在每列上是串行的，因此按行区间把工作分配给多个线程。
 * 结构搜索作为独立入口暴露，便于 Java 层复用已完成的生物群系栅格，
 * 只在需要时刷新标记。
 */
#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <pthread.h>
#include "cubiomes/finders.h"
#include "cubiomes/util.h"

// Supported Minecraft versions (indices used by the Java side)
// 支持的 Minecraft 版本（索引由 Java 端使用）
static const int versions[] = {
    MC_1_13_2, MC_1_14_4, MC_1_15_2, MC_1_16_1, MC_1_16_5, MC_1_17_1,
    MC_1_18_2, MC_1_19_2, MC_1_19_4, MC_1_20_6, MC_1_21_1, MC_1_21_3,
    MC_1_21_WD, MC_26_1, MC_26_2
};

// Supported structure types (indices used by the Java side)
// 支持的结构类型（索引由 Java 端使用）
static const int structures[] = {
    Village, Outpost, Desert_Pyramid, Jungle_Temple, Swamp_Hut, Igloo,
    Monument, Mansion, Ancient_City, Shipwreck, Ocean_Ruin, Ruined_Portal,
    Trail_Ruins, Trial_Chambers, -1, Fortress, Bastion, Ruined_Portal_N,
    End_City, End_Gateway
};

// A located structure: its x/z position and its type index
// 已定位的结构：其 x/z 坐标及其类型索引
typedef struct { jint x, z, type; } MapStructure;

// Work item for one worker thread: an inclusive row range of the raster.
// 单个工作线程的任务：栅格中一段连续的行区间（含首尾）。
typedef struct
{
    int mc;
    uint64_t seed;
    int dimension;
    int originX;
    int originZ;
    int step;
    int width;
    int startRow;
    int endRow;
    int biomeScale;
    const unsigned char (*colors)[3];
    unsigned char *biomes;
    unsigned char *pixels;
    int failed;
} RowTask;

// Number of supported versions
// 支持的版本数量
static int version_count(void)
{
    return (int)(sizeof(versions) / sizeof(versions[0]));
}

// Integer division that rounds toward negative infinity
// 向负无穷方向取整的整数除法
static int floor_div(int value, int divisor)
{
    return value / divisor - (value % divisor < 0);
}

// Whether a position lies inside the given rectangular region
// 判断一个位置是否位于给定的矩形区域内
static int inside(Pos p, int x, int z, int span_x, int span_z)
{
    return p.x >= x && p.z >= z && p.x < x + span_x && p.z < z + span_z;
}

// Render the biome rows assigned to this task.
// Each worker owns its own Generator and cache, so rows are fully
// independent and no locking is needed.
// 渲染分配给本任务的行。每个线程持有独立的 Generator 与缓存，
// 因此各行完全独立，无需加锁。
static void *render_rows(void *raw)
{
    RowTask *task = (RowTask *)raw;
    Generator generator;
    setupGenerator(&generator, task->mc, 0);
    applySeed(&generator, task->dimension, task->seed);

    Range sample = {task->biomeScale, 0, 0, 1, 1, 64 / task->biomeScale, 1};
    int *cache = allocCache(&generator, sample);
    if (!cache)
    {
        task->failed = 1;
        return NULL;
    }

    int previous_z = 0;
    for (int row = task->startRow; row <= task->endRow; row++)
    {
        sample.z = floor_div(task->originZ + row * task->step + task->step / 2, task->biomeScale);
        if (row > task->startRow && sample.z == previous_z)
        {
            memcpy(task->biomes + row * task->width, task->biomes + (row - 1) * task->width,
                (size_t)task->width);
            memcpy(task->pixels + 4 * row * task->width, task->pixels + 4 * (row - 1) * task->width,
                (size_t)(4 * task->width));
            continue;
        }
        previous_z = sample.z;
        int previous_x = 0;
        int id = 0;
        for (int col = 0; col < task->width; col++)
        {
            sample.x = floor_div(task->originX + col * task->step + task->step / 2, task->biomeScale);
            if (col == 0 || sample.x != previous_x)
            {
                if (genBiomes(&generator, cache, sample) != 0 || cache[0] < 0 || cache[0] >= 256)
                {
                    task->failed = 1;
                    break;
                }
                id = cache[0];
                previous_x = sample.x;
            }
            int pixel = row * task->width + col;
            task->biomes[pixel] = (unsigned char)id;
            task->pixels[4 * pixel] = task->colors[id][2];
            task->pixels[4 * pixel + 1] = task->colors[id][1];
            task->pixels[4 * pixel + 2] = task->colors[id][0];
            task->pixels[4 * pixel + 3] = (unsigned char)255;
        }
        if (task->failed)
            break;
    }
    free(cache);
    return NULL;
}

// Number of worker threads: all available cores.
// 工作线程数量：使用全部可用核心。
static int worker_count(int rows)
{
    int cores = (int)sysconf(_SC_NPROCESSORS_ONLN);
    if (cores < 1)
        cores = 1;
    if (cores > rows)
        cores = rows;
    if (cores > 16)
        cores = 16;
    return cores;
}

// Find structures of the given type within the region, up to capacity.
// type == -2 means "strongholds only"; other values index into structures[].
// 在区域内查找给定类型的结构，最多 capacity 个。
// type == -2 表示"仅要塞"；其他值索引 structures[]。
static int find_structures(Generator *generator, int mc, uint64_t seed, int x, int z,
    int span_x, int span_z, int type, MapStructure *positions, int capacity)
{
    int count = 0;
    if (type == -2)
    {
        if (generator->dim != DIM_OVERWORLD)
            return 0;
        StrongholdIter iter;
        initFirstStronghold(&iter, mc, seed);
        while (count < capacity && nextStronghold(&iter, generator))
        {
            if (inside(iter.pos, x, z, span_x, span_z))
            {
                positions[count].x = iter.pos.x;
                positions[count].z = iter.pos.z;
                positions[count].type = 1;
                count++;
            }
            if (iter.index == 128)
                break;
        }
        return count;
    }
    if (type < 0 || type >= (int)(sizeof(structures) / sizeof(structures[0])))
        return 0;
    int structure = structures[type];
    StructureConfig config;
    if (structure < 0 || !getStructureConfig(structure, mc, &config) || config.dim != generator->dim)
        return 0;
    SurfaceNoise end_noise;
    if (structure == End_City)
        initSurfaceNoise(&end_noise, DIM_END, seed);
    int region = config.regionSize * 16;
    int max_x = floor_div(x + span_x - 1, region);
    int max_z = floor_div(z + span_z - 1, region);
    for (int rz = floor_div(z, region); rz <= max_z && count < capacity; rz++)
    {
        for (int rx = floor_div(x, region); rx <= max_x && count < capacity; rx++)
        {
            Pos p;
            if (getStructurePos(structure, mc, seed, rx, rz, &p)
                && inside(p, x, z, span_x, span_z)
                && isViableStructurePos(structure, generator, p.x, p.z, 0)
                && (generator->dim != DIM_OVERWORLD || mc < MC_1_18
                    || isViableStructureTerrain(structure, generator, p.x, p.z))
                && (structure != End_City
                    || isViableEndCityTerrain(generator, &end_noise, p.x, p.z)))
            {
                positions[count].x = p.x;
                positions[count].z = p.z;
                positions[count].type = type + 2;
                count++;
            }
        }
    }
    return count;
}

// Copy the located structures into the Java int array as x, z, type triples.
// 将定位到的结构以 x、z、type 三元组写入 Java 的 int 数组。
static int publish_structures(JNIEnv *env, jintArray positions, MapStructure *found, int count)
{
    if (count <= 0)
        return count;
    jint *flat = (jint *)malloc((size_t)count * 3 * sizeof(jint));
    if (!flat)
        return -1;
    for (int i = 0; i < count; i++)
    {
        flat[i * 3] = found[i].x;
        flat[i * 3 + 1] = found[i].z;
        flat[i * 3 + 2] = found[i].type;
    }
    (*env)->SetIntArrayRegion(env, positions, 0, count * 3, flat);
    free(flat);
    return count;
}

// Locate structures only, assuming the caller already has the biome raster.
// 仅定位结构，假定调用方已持有生物群系栅格。
JNIEXPORT jint JNICALL
Java_com_cmc_launcher_game_seedmap_SeedMapNative_findStructures(
    JNIEnv *env, jclass clazz,
    jint version, jlong seed, jint x, jint z, jint step,
    jint width, jint height, jint dimension, jint type,
    jintArray positions, jint capacity)
{
    (void) clazz;
    if (version < 0 || version >= version_count())
        return -1;
    if (step < 1 || width < 1 || height < 1 || capacity <= 0)
        return -1;

    int mc = versions[version];
    Generator generator;
    setupGenerator(&generator, mc, 0);
    applySeed(&generator, dimension, (uint64_t)seed);

    MapStructure *found = (MapStructure *)calloc((size_t)capacity, sizeof(MapStructure));
    if (!found)
        return -1;

    int span_x = width * step;
    int span_z = height * step;
    int count;
    if (type != -3)
    {
        count = find_structures(&generator, mc, (uint64_t)seed, x, z,
            span_x, span_z, type, found, capacity);
    }
    else
    {
        count = find_structures(&generator, mc, (uint64_t)seed, x, z,
            span_x, span_z, -2, found, capacity);
        for (int i = 0; i < (int)(sizeof(structures) / sizeof(structures[0])) && count < capacity; i++)
            count += find_structures(&generator, mc, (uint64_t)seed, x, z,
                span_x, span_z, i, found + count, capacity - count);
    }

    count = publish_structures(env, positions, found, count);
    free(found);
    return count;
}

// Render a biome map for the given seed/region across all CPU cores.
// Fills the pixels (RGBA) and biomes (id) arrays. When type is not -1
// the structures are located as well; type == -3 means all structures.
// 使用全部 CPU 核心为给定的种子/区域渲染生物群系地图。
// 填充 pixels（RGBA）和 biomes（id）数组。type 不为 -1 时同时定位结构；
// type == -3 表示全部结构。
JNIEXPORT jint JNICALL
Java_com_cmc_launcher_game_seedmap_SeedMapNative_render(
    JNIEnv *env, jclass clazz,
    jint version, jlong seed, jint x, jint z, jint step,
    jint width, jint height, jint dimension, jint type,
    jbyteArray pixels, jbyteArray biomes, jintArray positions, jint capacity)
{
    (void) clazz;
    if (version < 0 || version >= version_count())
        return -1;
    if (step < 1 || width < 1 || height < 1)
        return -1;

    int mc = versions[version];
    unsigned char colors[256][3];
    initBiomeColors(colors);

    unsigned char *biome_out = (unsigned char *)(*env)->GetByteArrayElements(env, biomes, NULL);
    unsigned char *pixel_out = (unsigned char *)(*env)->GetByteArrayElements(env, pixels, NULL);
    if (!biome_out || !pixel_out)
    {
        if (biome_out)
            (*env)->ReleaseByteArrayElements(env, biomes, (jbyte *)biome_out, JNI_ABORT);
        if (pixel_out)
            (*env)->ReleaseByteArrayElements(env, pixels, (jbyte *)pixel_out, JNI_ABORT);
        return -1;
    }

    int biome_scale = dimension == DIM_END ? 16 : 4;
    int workers = worker_count(height);

    Generator generator;
    setupGenerator(&generator, mc, 0);
    applySeed(&generator, dimension, (uint64_t)seed);

    RowTask tasks[16];
    pthread_t threads[16];
    int started = 0;
    int rowsPerWorker = height / workers;
    int remainder = height % workers;
    int cursor = 0;
    for (int i = 0; i < workers; i++)
    {
        int rows = rowsPerWorker + (i < remainder ? 1 : 0);
        if (rows <= 0)
            continue;
        RowTask *task = &tasks[started];
        task->mc = mc;
        task->seed = (uint64_t)seed;
        task->dimension = dimension;
        task->originX = x;
        task->originZ = z;
        task->step = step;
        task->width = width;
        task->startRow = cursor;
        task->endRow = cursor + rows - 1;
        task->biomeScale = biome_scale;
        task->colors = (const unsigned char (*)[3])colors;
        task->biomes = biome_out;
        task->pixels = pixel_out;
        task->failed = 0;
        if (pthread_create(&threads[started], NULL, render_rows, task) != 0)
        {
            render_rows(task);
            threads[started] = 0;
        }
        started++;
        cursor += rows;
    }

    for (int i = 0; i < started; i++)
    {
        if (threads[i])
            pthread_join(threads[i], NULL);
    }

    int failed = 0;
    for (int i = 0; i < started; i++)
    {
        if (tasks[i].failed)
            failed = 1;
    }

    (*env)->ReleaseByteArrayElements(env, biomes, (jbyte *)biome_out, failed ? JNI_ABORT : 0);
    (*env)->ReleaseByteArrayElements(env, pixels, (jbyte *)pixel_out, failed ? JNI_ABORT : 0);
    if (failed)
        return -1;

    if (type == -1 || capacity <= 0)
        return 0;

    MapStructure *found = (MapStructure *)calloc((size_t)capacity, sizeof(MapStructure));
    if (!found)
        return -1;

    int span_x = width * step;
    int span_z = height * step;
    int count;
    if (type != -3)
    {
        count = find_structures(&generator, mc, (uint64_t)seed, x, z,
            span_x, span_z, type, found, capacity);
    }
    else
    {
        count = find_structures(&generator, mc, (uint64_t)seed, x, z,
            span_x, span_z, -2, found, capacity);
        for (int i = 0; i < (int)(sizeof(structures) / sizeof(structures[0])) && count < capacity; i++)
            count += find_structures(&generator, mc, (uint64_t)seed, x, z,
                span_x, span_z, i, found + count, capacity - count);
    }

    count = publish_structures(env, positions, found, count);
    free(found);
    return count;
}

// Return the display name of a biome for the given version
// 返回给定版本下某个生物群系的显示名称
JNIEXPORT jstring JNICALL
Java_com_cmc_launcher_game_seedmap_SeedMapNative_biomeName(
    JNIEnv *env, jclass clazz, jint version, jint id)
{
    (void) clazz;
    if (version < 0 || version >= version_count() || id < 0 || id >= 256)
        return NULL;
    const char *name = biome2str(versions[version], id);
    if (!name)
        return NULL;
    return (*env)->NewStringUTF(env, name);
}