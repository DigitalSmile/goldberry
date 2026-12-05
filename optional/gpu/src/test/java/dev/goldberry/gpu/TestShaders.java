package dev.goldberry.gpu;

/// The tests' own shaders, compiled from `src/test/shaders` by
/// `:optional:gpu:compileShaders` into test resources: a mesh with vertex buffers, which
/// no shader the toolkit ships reads.
final class TestShaders {

    static final String DIRECTORY = "/dev/goldberry/gpu/testshaders/";

    /// Bytes from one mesh vertex to the next: a `float3` position, then a
    /// `float4` colour.
    static final int MESH_STRIDE = 28;

    private TestShaders() {}

    /// `mesh.vert`: a position and a colour from vertex slot 0, locations 0 and
    /// 1, placed by one row-major `float4x4` in uniform block 0.
    static ShaderCode meshVertex() {
        return ShaderCode.load(
                ShaderStage.VERTEX, DIRECTORY + "mesh.vert", 0, 1, TestShaders.class::getResourceAsStream);
    }

    /// `mesh.frag`: the colour, as it is.
    static ShaderCode meshFragment() {
        return ShaderCode.load(
                ShaderStage.FRAGMENT, DIRECTORY + "mesh.frag", 0, 0, TestShaders.class::getResourceAsStream);
    }

    /// `fullscreen.vert`: one triangle over the whole target from the vertex
    /// id, with a texture coordinate per pixel. Three vertices.
    static ShaderCode fullscreenVertex() {
        return ShaderCode.load(
                ShaderStage.VERTEX, DIRECTORY + "fullscreen.vert", 0, 0, TestShaders.class::getResourceAsStream);
    }

    /// `sample.frag`: one texture's first channel as grey.
    static ShaderCode sampleFragment() {
        return ShaderCode.load(
                ShaderStage.FRAGMENT, DIRECTORY + "sample.frag", 1, 0, TestShaders.class::getResourceAsStream);
    }

    /// `array.frag`: one layer of a texture array, the layer a float in
    /// fragment uniform block 0.
    static ShaderCode arrayFragment() {
        return ShaderCode.load(
                ShaderStage.FRAGMENT, DIRECTORY + "array.frag", 1, 1, TestShaders.class::getResourceAsStream);
    }

    /// `shadowed.frag`: a colour texture in sampler slot 0, read through a
    /// plain sampler, darkened by a depth map in slot 1, read through a
    /// comparison sampler against the reference in fragment uniform block 0.
    static ShaderCode shadowedFragment() {
        return ShaderCode.load(
                ShaderStage.FRAGMENT, DIRECTORY + "shadowed.frag", 2, 1, TestShaders.class::getResourceAsStream);
    }

    /// `cube.frag`: a cube texture sampled along one direction, a `float3` in
    /// fragment uniform block 0.
    static ShaderCode cubeFragment() {
        return ShaderCode.load(
                ShaderStage.FRAGMENT, DIRECTORY + "cube.frag", 1, 1, TestShaders.class::getResourceAsStream);
    }

    /// `volume.frag`: a 3D texture sampled at the pixel's texture coordinate
    /// and a depth, a float in fragment uniform block 0.
    static ShaderCode volumeFragment() {
        return ShaderCode.load(
                ShaderStage.FRAGMENT, DIRECTORY + "volume.frag", 1, 1, TestShaders.class::getResourceAsStream);
    }

    /// `depthonly.frag`: writes nothing, for a pipeline with no colour target.
    static ShaderCode depthOnlyFragment() {
        return ShaderCode.load(
                ShaderStage.FRAGMENT, DIRECTORY + "depthonly.frag", 0, 0, TestShaders.class::getResourceAsStream);
    }

    /// `scale.comp`: `output[i] = input[i] * scale`, over workgroups of 64,
    /// reading one storage buffer, writing one, with the scale in uniform
    /// block 0.
    static ComputeCode scaleCompute() {
        return ComputeCode.load(
                DIRECTORY + "scale.comp",
                ComputeCode.builder(64, 1, 1)
                        .readOnlyStorageBuffers(1)
                        .readWriteStorageBuffers(1)
                        .uniformBuffers(1),
                TestShaders.class::getResourceAsStream);
    }

    /// `storage.vert`: a red vertex at `vertices[id].xy`, read from storage
    /// buffer slot 0. Pairs with [#meshFragment].
    static ShaderCode storageVertex() {
        return ShaderCode.load(
                DIRECTORY + "storage.vert",
                ShaderCode.builder(ShaderStage.VERTEX).storageBuffers(1),
                TestShaders.class::getResourceAsStream);
    }

    /// `command.comp`: one thread writing the four words of uniform block 0
    /// into the read-write storage buffer, as an indirect command.
    static ComputeCode commandCompute() {
        return ComputeCode.load(
                DIRECTORY + "command.comp",
                ComputeCode.builder(1, 1, 1).readWriteStorageBuffers(1).uniformBuffers(1),
                TestShaders.class::getResourceAsStream);
    }

    /// `sampled.comp`: four threads, each sampling the texture in sampler
    /// slot 0 at the centre of its column of the middle row and writing it to
    /// its texel of the read-write storage texture's first row.
    static ComputeCode sampledCompute() {
        return ComputeCode.load(
                DIRECTORY + "sampled.comp",
                ComputeCode.builder(4, 1, 1).samplers(1).readWriteStorageTextures(1),
                TestShaders.class::getResourceAsStream);
    }

    /// `displaced.vert`: [#meshVertex]'s inputs, placed with no matrix and
    /// moved by the `xy` of texel (0, 0) of storage texture slot 0.
    static ShaderCode displacedVertex() {
        return ShaderCode.load(
                DIRECTORY + "displaced.vert",
                ShaderCode.builder(ShaderStage.VERTEX).storageTextures(1),
                TestShaders.class::getResourceAsStream);
    }

    /// The vertex layout both describe.
    static VertexBufferLayout meshLayout() {
        return VertexBufferLayout.perVertex(
                0,
                MESH_STRIDE,
                VertexAttribute.of(0, VertexFormat.FLOAT3, 0),
                VertexAttribute.of(1, VertexFormat.FLOAT4, 12));
    }
}
