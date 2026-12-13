import * as THREE from 'three';

export async function loadRiftLight(origin, scale) {
  const response = await fetch('town/rift-light.bin.gz?v=1');
  if (!response.ok) throw new Error(`Rift lighting HTTP ${response.status}`);
  const buffer = await new Response(response.body.pipeThrough(new DecompressionStream('gzip'))).arrayBuffer();
  const headerSize = new DataView(buffer).getUint32(0, true);
  const { origin: start, size, step, ambient, maxLight } = JSON.parse(new TextDecoder().decode(new Uint8Array(buffer, 4, headerSize)));
  const pixels = new Uint8Array(buffer, 4 + headerSize);
  if (pixels.length !== size[0] * size[1] * size[2] * 4) throw new Error('Invalid Rift light volume');

  const texture = new THREE.Data3DTexture(pixels, ...size);
  texture.minFilter = texture.magFilter = THREE.LinearFilter;
  texture.needsUpdate = true;
  const uniforms = {
    riftLight: { value: texture },
    riftLightOrigin: { value: new THREE.Vector3(...origin).sub(new THREE.Vector3(...start)).divideScalar(step).addScalar(0.5) },
    riftLightExtent: { value: new THREE.Vector3(...size) },
    riftLightStep: { value: step * scale },
    riftLightMax: { value: maxLight },
  };

  function shade(material) {
    material.onBeforeCompile = (shader) => {
      Object.assign(shader.uniforms, uniforms);
      shader.vertexShader = `varying vec3 riftLightPosition;\n${shader.vertexShader}`
        .replace('#include <begin_vertex>', `#include <begin_vertex>
          // Sample just in front of the face so the light falls on the facing side of walls.
          riftLightPosition = position + normal * 0.45;
        `);
      shader.fragmentShader = `varying vec3 riftLightPosition;
        uniform highp sampler3D riftLight;
        uniform vec3 riftLightOrigin, riftLightExtent;
        uniform float riftLightStep, riftLightMax;
        ${shader.fragmentShader}`
        .replace('#include <opaque_fragment>', `
          vec3 lightUV = (riftLightOrigin + riftLightPosition.xzy / riftLightStep) / riftLightExtent;
          vec3 illumination = texture(riftLight, lightUV).rgb * riftLightMax;
          outgoingLight *= illumination.r > 0.0 ? illumination : vec3(${ambient.join(', ')});
          #include <opaque_fragment>
        `);
    };
  }

  return { shade, ambient, dispose: () => texture.dispose() };
}
