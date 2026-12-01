/**
 * @file seedmap.c
 * @brief Native implementation of the Minecraft seed map renderer
 *        Minecraft 种子地图渲染器的原生实现
 *
 * This JNI module renders a biome map for a given world seed and also locates
 * world structures (villages, strongholds, etc.) within the requested region.
 * It is used by the seed map feature of the launcher.
 * 本 JNI 模块为给定的世界种子渲染生物群系地图，并定位请求区域内的
 * 世界结构（村庄、要塞等）。它被启动器的种子地图功能使用。
 */
#include <jni.h>
#include <stdlib.h>
#include <string.h>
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

// Render a biome map and locate structures for the given seed/region.
// Fills the pixels (RGBA) and biomes (id) arrays, and optionally the
// positions array with located structures. Returns the number of structures
// found, or a negative value on error.
// 为给定的种子/区域渲染生物群系地图并定位结构。
// 填充 pixels（RGBA）和 biomes（id）数组，并可选地填充 positions 数组
// 以包含已定位的结构。返回找到的结构数量，出错时返回负值。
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
    Generator generator;
    setupGenerator(&generator, mc, 0);
    applySeed(&generator, dimension, (uint64_t)seed);
    unsigned char colors[256][3];
    initBiomeColors(colors);
    int biome_scale = dimension == DIM_END ? 16 : 4;
    Range sample = {biome_scale, 0, 0, 1, 1, 64 / biome_scale, 1};
    int *cache = allocCache(&generator, sample);
    if (!cache)
        return -1;
    unsigned char *biome_out = (unsigned char *)(*env)->GetByteArrayElements(env, biomes, NULL);
    unsigned char *pixel_out = (unsigned char *)(*env)->GetByteArrayElements(env, pixels, NULL);
    if (!biome_out || !pixel_out)
    {
        if (biome_out)
            (*env)->ReleaseByteArrayElements(env, biomes, (jbyte *)biome_out, JNI_ABORT);
        if (pixel_out)
            (*env)->ReleaseByteArrayElements(env, pixels, (jbyte *)pixel_out, JNI_ABORT);
        free(cache);
        return -1;
    }
    int status = 0;
    int previous_z = 0;
    for (int row = 0; row < height && status == 0; row++)
    {
        sample.z = floor_div(z + row * step + step / 2, biome_scale);
        if (row > 0 && sample.z == previous_z)
        {
            memcpy(biome_out + row * width, biome_out + (row - 1) * width, (size_t)width);
            memcpy(pixel_out + 4 * row * width, pixel_out + 4 * (row - 1) * width, (size_t)(4 * width));
            continue;
        }
        previous_z = sample.z;
        int previous_x = 0;
        int id = 0;
        for (int col = 0; col < width; col++)
        {
            sample.x = floor_div(x + col * step + step / 2, biome_scale);
            if (col == 0 || sample.x != previous_x)
            {
                if (genBiomes(&generator, cache, sample) != 0 || cache[0] < 0 || cache[0] >= 256)
                {
                    status = -1;
                    break;
                }
                id = cache[0];
                previous_x = sample.x;
            }
            int pixel = row * width + col;
            biome_out[pixel] = (unsigned char)id;
            pixel_out[4 * pixel] = colors[id][2];
            pixel_out[4 * pixel + 1] = colors[id][1];
            pixel_out[4 * pixel + 2] = colors[id][0];
            pixel_out[4 * pixel + 3] = (unsigned char)255;
        }
    }
    free(cache);
    (*env)->ReleaseByteArrayElements(env, biomes, (jbyte *)biome_out, status == 0 ? 0 : JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env, pixels, (jbyte *)pixel_out, status == 0 ? 0 : JNI_ABORT);
    if (status != 0)
        return -1;
    if (capacity <= 0)
        return 0;
    MapStructure *found = (MapStructure *)calloc((size_t)capacity, sizeof(MapStructure));
    if (!found)
        return -1;
    int span_x = width * step;
    int span_z = height * step;
    int count;
    if (type != -3)
        count = find_structures(&generator, mc, (uint64_t)seed, x, z, span_x, span_z, type, found, capacity);
    else
    {
        count = find_structures(&generator, mc, (uint64_t)seed, x, z, span_x, span_z, -2, found, capacity);
        for (int i = 0; i < (int)(sizeof(structures) / sizeof(structures[0])) && count < capacity; i++)
            count += find_structures(&generator, mc, (uint64_t)seed, x, z, span_x, span_z, i, found + count, capacity - count);
    }
    if (count > 0)
    {
        jint *flat = (jint *)malloc((size_t)count * 3 * sizeof(jint));
        if (flat)
        {
            for (int i = 0; i < count; i++)
            {
                flat[i * 3] = found[i].x;
                flat[i * 3 + 1] = found[i].z;
                flat[i * 3 + 2] = found[i].type;
            }
            (*env)->SetIntArrayRegion(env, positions, 0, count * 3, flat);
            free(flat);
        }
        else
            count = -1;
    }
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
