#include <jni.h>
#include <pthread.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include "cubiomes/finders.h"
#include "cubiomes/util.h"

static const int versions[] = {
    MC_1_13_2, MC_1_14_4, MC_1_15_2, MC_1_16_1, MC_1_16_5, MC_1_17_1,
    MC_1_18_2, MC_1_19_2, MC_1_19_4, MC_1_20_6, MC_1_21_1, MC_1_21_3,
    MC_1_21_WD, MC_26_1, MC_26_2
};

static const int structures[] = {
    Village, Outpost, Desert_Pyramid, Jungle_Temple, Swamp_Hut, Igloo,
    Monument, Mansion, Ancient_City, Shipwreck, Ocean_Ruin, Ruined_Portal,
    Trail_Ruins, Trial_Chambers, -1, Fortress, Bastion, Ruined_Portal_N,
    End_City, End_Gateway
};

typedef struct { jint x, z, type; } MapStructure;

static int version_count(void)
{
    return (int)(sizeof(versions) / sizeof(versions[0]));
}

static int floor_div(int value, int divisor)
{
    return value / divisor - (value % divisor < 0);
}

static int inside(Pos p, int x, int z, int span_x, int span_z)
{
    return p.x >= x && p.z >= z && p.x < x + span_x && p.z < z + span_z;
}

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

typedef struct {
    int mc;
    uint64_t seed;
    int dimension;
    int biome_scale;
    int x;
    int z;
    int step;
    int width;
    int height;
    int row_begin;
    int row_end;
    unsigned char *biomes;
    unsigned char *pixels;
    int failed;
} RenderJob;

static void render_rows(RenderJob *job)
{
    Generator generator;
    setupGenerator(&generator, job->mc, 0);
    applySeed(&generator, job->dimension, job->seed);
    unsigned char colors[256][3];
    initBiomeColors(colors);
    Range sample = {job->biome_scale, 0, 0, 1, 1, 64 / job->biome_scale, 1};
    int *cache = allocCache(&generator, sample);
    if (!cache)
    {
        job->failed = 1;
        return;
    }
    int previous_z = 0;
    for (int row = job->row_begin; row < job->row_end; row++)
    {
        sample.z = floor_div(job->z + row * job->step + job->step / 2, job->biome_scale);
        if (row > job->row_begin && sample.z == previous_z)
        {
            memcpy(job->biomes + row * job->width, job->biomes + (row - 1) * job->width, (size_t)job->width);
            memcpy(job->pixels + 4 * row * job->width, job->pixels + 4 * (row - 1) * job->width, (size_t)(4 * job->width));
            continue;
        }
        previous_z = sample.z;
        int previous_x = 0;
        int id = 0;
        unsigned char red = 0;
        unsigned char green = 0;
        unsigned char blue = 0;
        for (int col = 0; col < job->width; col++)
        {
            sample.x = floor_div(job->x + col * job->step + job->step / 2, job->biome_scale);
            if (col == 0 || sample.x != previous_x)
            {
                if (genBiomes(&generator, cache, sample) != 0 || cache[0] < 0 || cache[0] >= 256)
                {
                    free(cache);
                    job->failed = 1;
                    return;
                }
                id = cache[0];
                red = colors[id][2];
                green = colors[id][1];
                blue = colors[id][0];
                previous_x = sample.x;
            }
            int pixel = row * job->width + col;
            job->biomes[pixel] = (unsigned char)id;
            int offset = 4 * pixel;
            job->pixels[offset] = red;
            job->pixels[offset + 1] = green;
            job->pixels[offset + 2] = blue;
            job->pixels[offset + 3] = (unsigned char)255;
        }
    }
    free(cache);
}

static void *render_thread(void *argument)
{
    render_rows((RenderJob *)argument);
    return NULL;
}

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
    int biome_scale = dimension == DIM_END ? 16 : 4;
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
    int status = 0;
    int threads = (int)sysconf(_SC_NPROCESSORS_ONLN);
    if (threads < 1)
        threads = 1;
    if (threads > 8)
        threads = 8;
    if (threads > height)
        threads = height;
    RenderJob jobs[8];
    pthread_t handles[8];
    int started = 0;
    if (threads <= 1)
    {
        RenderJob job;
        job.mc = mc;
        job.seed = (uint64_t)seed;
        job.dimension = dimension;
        job.biome_scale = biome_scale;
        job.x = x;
        job.z = z;
        job.step = step;
        job.width = width;
        job.height = height;
        job.row_begin = 0;
        job.row_end = height;
        job.biomes = biome_out;
        job.pixels = pixel_out;
        job.failed = 0;
        render_rows(&job);
        if (job.failed)
            status = -1;
    }
    else
    {
        for (int index = 0; index < threads; index++)
        {
            RenderJob *job = &jobs[index];
            job->mc = mc;
            job->seed = (uint64_t)seed;
            job->dimension = dimension;
            job->biome_scale = biome_scale;
            job->x = x;
            job->z = z;
            job->step = step;
            job->width = width;
            job->height = height;
            job->row_begin = (int)((long long)height * index / threads);
            job->row_end = (int)((long long)height * (index + 1) / threads);
            job->biomes = biome_out;
            job->pixels = pixel_out;
            job->failed = 0;
            if (job->row_begin >= job->row_end)
                continue;
            if (pthread_create(&handles[started], NULL, render_thread, job) == 0)
                started++;
            else
                render_rows(job);
        }
        for (int index = 0; index < started; index++)
            pthread_join(handles[index], NULL);
        for (int index = 0; index < threads; index++)
        {
            if (jobs[index].failed)
                status = -1;
        }
    }
    (*env)->ReleaseByteArrayElements(env, biomes, (jbyte *)biome_out, status == 0 ? 0 : JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env, pixels, (jbyte *)pixel_out, status == 0 ? 0 : JNI_ABORT);
    if (status != 0)
        return -1;
    if (capacity <= 0)
        return 0;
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
