import * as THREE from 'three';

// Reuse the lit architecture only while the view, floor origin and wall
// masks stay fixed. Restore depth too, so pillars still occlude actors.
export function createRiftBackdrop(scene, renderer) {
  const view = new THREE.Matrix4(), lastView = new THREE.Matrix4();
  const origin = new THREE.Vector3(), clear = new THREE.Color();
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.Float32BufferAttribute([-1,-1,0, 3,-1,0, -1,3,0], 3));
  const material = new THREE.ShaderMaterial({
    uniforms: { image: { value: null }, depthMap: { value: null } },
    vertexShader: 'void main(){gl_Position=vec4(position,1.0);}',
    fragmentShader: `
      uniform sampler2D image;
      uniform highp sampler2D depthMap;
      void main(){
        ivec2 p = ivec2(gl_FragCoord.xy);
        gl_FragDepth = texelFetch(depthMap, p, 0).r;
        gl_FragColor = texelFetch(image, p, 0);
        #include <colorspace_fragment>
      }`,
    depthFunc: THREE.AlwaysDepth, toneMapped: false,
  });
  const quad = new THREE.Mesh(geometry, material);
  quad.frustumCulled = false;
  quad.renderOrder = -10000;
  quad.visible = false;
  scene.add(quad);

  let room, target, stable = 0;
  const versions = [];
  function reset() {
    if (target) target.dispose();
    target = room = null;
    material.uniforms.image.value = material.uniforms.depthMap.value = null;
    versions.length = stable = 0;
  }
  function render(camera, group, meshes) {
    const { width, height } = renderer.domElement;
    if (!meshes || width * height > 4000000) {
      reset();
      renderer.render(scene, camera);
      return;
    }
    if (target && (target.width !== width || target.height !== height)) reset();
    view.multiplyMatrices(camera.projectionMatrix, camera.matrixWorldInverse);
    let changed = meshes !== room || !origin.equals(group.position);
    for (let i = 0; i < 16; i++) {
      if (Math.abs(view.elements[i] - lastView.elements[i]) > 1e-4) changed = true;
    }
    for (let i = 0; i < meshes.length; i++) {
      const version = meshes[i].geometry.index.version;
      if (version !== versions[i]) changed = true;
      versions[i] = version;
    }
    if (changed) {
      origin.copy(group.position);
      lastView.copy(view);
      room = meshes;
      stable = 0;
    }
    if (++stable < 3) {
      renderer.render(scene, camera);
      return;
    }
    if (stable === 3) {
      if (!target) {
        target = new THREE.WebGLRenderTarget(width, height, {
          colorSpace: THREE.SRGBColorSpace, depthTexture: new THREE.DepthTexture(width, height),
          minFilter: THREE.NearestFilter, magFilter: THREE.NearestFilter,
        });
        material.uniforms.image.value = target.texture;
        material.uniforms.depthMap.value = target.depthTexture;
      }
      const alpha = renderer.getClearAlpha();
      renderer.getClearColor(clear);
      for (const m of meshes) if (m.userData.riftEffect) m.visible = false;
      try {
        renderer.setClearColor(scene.background, 1);
        renderer.setRenderTarget(target);
        renderer.render(group, camera);
      } finally {
        renderer.setRenderTarget(null);
        renderer.setClearColor(clear, alpha);
        for (const m of meshes) if (m.userData.riftEffect) m.visible = true;
      }
    }
    quad.visible = true;
    for (const m of meshes) if (!m.userData.riftEffect) m.visible = false;
    try { renderer.render(scene, camera); }
    finally {
      for (const m of meshes) m.visible = true;
      quad.visible = false;
    }
  }
  return { render, reset };
}
