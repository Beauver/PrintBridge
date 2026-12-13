import {
  AmbientLight,
  Box3,
  BufferAttribute,
  BufferGeometry,
  DirectionalLight,
  Group,
  LineBasicMaterial,
  LineSegments,
  Material,
  Matrix3,
  Mesh,
  MeshStandardMaterial,
  Object3D,
  PerspectiveCamera,
  Raycaster,
  Scene,
  Vector2,
  Vector3,
  WebGLRenderer,
} from 'three';
import { OrbitControls } from 'three/addons/controls/OrbitControls.js';
import { TransformControls } from 'three/addons/controls/TransformControls.js';
import { PreviewBed } from '../../../core/models/model-preview.model';
import { EditorScene } from '../../../core/models/web-slicer.model';
import {
  bedLines,
  cameraPlacement,
  NEUTRAL_COLOR,
} from '../../../shared/model-viewer/preview-scene';
import {
  CanvasObject,
  EditorCanvasEvents,
  EditorCanvasHandle,
  ToolpathView,
} from './editor-canvas-factory';
import { liftOf, ObjectShape, rotationOf } from './editor-model';

/** Drawn over an object that sticks out of the bed. */
const OUTSIDE_COLOR = '#fd7e14';
const SELECTED_GLOW = '#3d5a99';
/** A pointer that moved less than this between down and up clicked, it didn't drag (px). */
const CLICK_DISTANCE = 4;

/** One object in the scene: `holder` places it, its child meshes carry the fixed shape. */
interface ObjectNode {
  id: number;
  holder: Group;
  meshes: Mesh[];
}

/**
 * The editor's 3D view (#108): the bed, the objects of one plate, orbit controls to look around
 * and a move handle on the selected object (only on the bed's x and y: objects rest on the bed).
 * It renders only when something changes.
 */
export class EditorCanvas implements EditorCanvasHandle {
  private readonly renderer: WebGLRenderer;
  private readonly scene = new Scene();
  private readonly camera = new PerspectiveCamera(40, 1, 0.1, 10000);
  private readonly orbit: OrbitControls;
  private readonly mover: TransformControls;
  private readonly resizeObserver: ResizeObserver;
  private readonly content = new Group();
  private readonly raycaster = new Raycaster();
  private nodes: ObjectNode[] = [];
  private visibleIds = new Set<number>();
  private layFlatMode = false;
  private pointerDown: Vector2 | null = null;
  private dragging = false;
  private bedGroup: Group | null = null;
  /** The sliced toolpaths while they are shown instead of the objects (#113). */
  private toolpaths: LineSegments | null = null;

  constructor(
    private readonly host: HTMLElement,
    private bed: PreviewBed | null,
    private readonly events: EditorCanvasEvents,
  ) {
    this.renderer = new WebGLRenderer({ antialias: true, alpha: true });
    this.renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2));
    host.appendChild(this.renderer.domElement);
    this.camera.up.set(0, 0, 1);
    this.scene.add(new AmbientLight('#ffffff', 1.2));
    const sun = new DirectionalLight('#ffffff', 1.6);
    sun.position.set(-1, -2, 3);
    this.scene.add(sun);
    this.drawBed();
    this.scene.add(this.content);
    this.orbit = new OrbitControls(this.camera, this.renderer.domElement);
    this.orbit.addEventListener('change', () => {
      this.render();
    });
    this.mover = new TransformControls(this.camera, this.renderer.domElement);
    this.mover.setMode('translate');
    this.mover.showZ = false;
    this.mover.addEventListener('change', () => {
      this.render();
    });
    this.mover.addEventListener('dragging-changed', (event) => {
      this.onDraggingChanged(event.value as boolean);
    });
    this.scene.add(this.mover.getHelper());
    const canvas = this.renderer.domElement;
    canvas.addEventListener('pointerdown', this.onPointerDown);
    canvas.addEventListener('pointerup', this.onPointerUp);
    this.resizeObserver = new ResizeObserver(() => {
      this.resize();
    });
    this.resizeObserver.observe(host);
    this.resize();
  }

  load(scene: EditorScene, shapes: readonly ObjectShape[]): void {
    this.mover.detach();
    this.clear();
    this.nodes = scene.objects.map((object, id) => {
      const shape = shapes[id];
      const holder = new Group();
      const meshes: Mesh[] = [];
      for (const part of object.parts) {
        const geometry = new BufferGeometry();
        geometry.setAttribute('position', new BufferAttribute(part.positions, 3));
        geometry.setIndex(new BufferAttribute(part.indices, 1));
        // Flat shading: STL corners are shared between faces, smooth normals would blur the edges.
        const material = new MeshStandardMaterial({
          color: NEUTRAL_COLOR,
          flatShading: true,
          roughness: 0.7,
          metalness: 0.05,
        });
        const mesh = new Mesh(geometry, material);
        mesh.matrixAutoUpdate = false;
        mesh.matrix.copy(shape.base);
        mesh.userData['objectId'] = id;
        holder.add(mesh);
        meshes.push(mesh);
      }
      holder.userData['objectId'] = id;
      holder.visible = false;
      this.content.add(holder);
      return { id, holder, meshes };
    });
    this.render();
  }

  show(
    plate: number,
    objects: readonly CanvasObject[],
    selectedId: number | null,
    frame: boolean,
  ): void {
    this.visibleIds = new Set<number>();
    for (const node of this.nodes) {
      node.holder.visible = false;
    }
    for (const entry of objects) {
      const node = this.nodes[entry.object.id];
      if (!node || entry.object.plate !== plate) {
        continue;
      }
      this.place(node, entry, node.id === selectedId);
      this.visibleIds.add(node.id);
    }
    const selected = this.nodes.find((node) => {
      return node.id === selectedId && this.visibleIds.has(node.id);
    });
    if (selected && !this.layFlatMode && !this.toolpaths) {
      this.mover.attach(selected.holder);
    } else {
      this.mover.detach();
    }
    if (frame) {
      this.frame();
    }
    this.render();
  }

  setBed(bed: PreviewBed | null): void {
    this.bed = bed;
    this.drawBed();
    this.render();
  }

  setLayFlatMode(on: boolean): void {
    this.layFlatMode = on;
    if (on) {
      this.mover.detach();
    }
    this.renderer.domElement.style.cursor = cursorFor(on);
    this.render();
  }

  showToolpaths(toolpaths: ToolpathView | null): void {
    this.removeToolpaths();
    this.content.visible = toolpaths === null;
    if (toolpaths) {
      this.mover.detach();
      const geometry = new BufferGeometry();
      geometry.setAttribute('position', new BufferAttribute(toolpaths.positions, 3));
      geometry.setAttribute('color', new BufferAttribute(toolpaths.colors, 3));
      this.toolpaths = new LineSegments(geometry, new LineBasicMaterial({ vertexColors: true }));
      this.scene.add(this.toolpaths);
    }
    this.render();
  }

  setToolpathRange(segments: number): void {
    this.toolpaths?.geometry.setDrawRange(0, segments * 2);
    this.render();
  }

  dispose(): void {
    const canvas = this.renderer.domElement;
    canvas.removeEventListener('pointerdown', this.onPointerDown);
    canvas.removeEventListener('pointerup', this.onPointerUp);
    this.resizeObserver.disconnect();
    this.mover.detach();
    this.mover.dispose();
    this.orbit.dispose();
    this.removeToolpaths();
    this.clear();
    this.renderer.dispose();
    canvas.remove();
  }

  private place(node: ObjectNode, entry: CanvasObject, selected: boolean): void {
    const transform = entry.object.transform;
    node.holder.visible = true;
    node.holder.position.set(transform.x, transform.y, liftOf(entry.shape, transform));
    node.holder.rotation.copy(rotationOf(transform));
    node.holder.scale.set(transform.scale.x, transform.scale.y, transform.scale.z);
    node.meshes.forEach((mesh, index) => {
      const material = mesh.material as MeshStandardMaterial;
      if (entry.outside) {
        material.color.set(OUTSIDE_COLOR);
      } else {
        material.color.set(entry.colors[index] ?? NEUTRAL_COLOR);
      }
      if (selected) {
        material.emissive.set(SELECTED_GLOW);
      } else {
        material.emissive.set('#000000');
      }
    });
  }

  /** Points the camera at what is on the plate, or at the bed when the plate is empty. */
  private frame(): void {
    // Meshes with a fixed matrix only get their world position on render; measure after updating it.
    this.scene.updateMatrixWorld(true);
    let bounds = new Box3();
    for (const node of this.nodes) {
      if (this.visibleIds.has(node.id)) {
        bounds.expandByObject(node.holder);
      }
    }
    if (bounds.isEmpty() && this.bed) {
      bounds = new Box3(new Vector3(0, 0, 0), new Vector3(this.bed.x, this.bed.y, 0));
    }
    if (bounds.isEmpty()) {
      return;
    }
    const placement = cameraPlacement(bounds, this.camera.fov);
    this.camera.position.copy(placement.position);
    this.orbit.target.copy(placement.target);
    const distance = placement.position.distanceTo(placement.target);
    this.camera.near = Math.max(0.1, distance / 1000);
    this.camera.far = distance * 20;
    this.camera.updateProjectionMatrix();
    this.orbit.update();
  }

  private onDraggingChanged(dragging: boolean): void {
    this.dragging = dragging;
    this.orbit.enabled = !dragging;
    const holder = this.mover.object;
    if (dragging || !holder) {
      return;
    }
    this.events.moved(holder.userData['objectId'] as number, holder.position.x, holder.position.y);
  }

  private readonly onPointerDown = (event: PointerEvent): void => {
    this.pointerDown = new Vector2(event.clientX, event.clientY);
  };

  /** A click (not a drag) selects the object under the pointer, or picks a face in lay-flat mode. */
  private readonly onPointerUp = (event: PointerEvent): void => {
    const down = this.pointerDown;
    this.pointerDown = null;
    if (
      !down ||
      this.dragging ||
      down.distanceTo(new Vector2(event.clientX, event.clientY)) > CLICK_DISTANCE
    ) {
      return;
    }
    if (this.toolpaths) {
      return;
    }
    const hit = this.hitAt(event);
    if (this.layFlatMode) {
      if (hit?.face) {
        const normal = hit.face.normal
          .clone()
          .applyMatrix3(new Matrix3().getNormalMatrix(hit.object.matrixWorld))
          .normalize();
        this.events.facePicked(hit.object.userData['objectId'] as number, normal);
      }
      return;
    }
    if (hit) {
      this.events.selected(hit.object.userData['objectId'] as number);
    } else {
      this.events.selected(null);
    }
  };

  private hitAt(event: PointerEvent) {
    const rectangle = this.renderer.domElement.getBoundingClientRect();
    const pointer = new Vector2(
      ((event.clientX - rectangle.left) / rectangle.width) * 2 - 1,
      -((event.clientY - rectangle.top) / rectangle.height) * 2 + 1,
    );
    this.raycaster.setFromCamera(pointer, this.camera);
    const candidates: Object3D[] = [];
    for (const node of this.nodes) {
      if (this.visibleIds.has(node.id)) {
        candidates.push(...node.meshes);
      }
    }
    return this.raycaster.intersectObjects(candidates, false)[0] ?? null;
  }

  private removeToolpaths(): void {
    if (this.toolpaths) {
      this.scene.remove(this.toolpaths);
      disposeLine(this.toolpaths);
      this.toolpaths = null;
    }
  }

  private drawBed(): void {
    if (this.bedGroup) {
      this.scene.remove(this.bedGroup);
      this.bedGroup.traverse(disposeLine);
      this.bedGroup = null;
    }
    if (this.bed) {
      this.bedGroup = bedLines(this.bed);
      this.scene.add(this.bedGroup);
    }
  }

  private clear(): void {
    for (const node of this.nodes) {
      this.content.remove(node.holder);
      for (const mesh of node.meshes) {
        mesh.geometry.dispose();
        const materials: Material[] = [mesh.material].flat();
        for (const material of materials) {
          material.dispose();
        }
      }
    }
    this.nodes = [];
    this.visibleIds = new Set<number>();
  }

  private resize(): void {
    const width = Math.max(this.host.clientWidth, 1);
    const height = Math.max(this.host.clientHeight, 1);
    this.renderer.setSize(width, height);
    this.camera.aspect = width / height;
    this.camera.updateProjectionMatrix();
    this.render();
  }

  private render(): void {
    this.renderer.render(this.scene, this.camera);
  }
}

function disposeLine(object: Object3D): void {
  if (object instanceof LineSegments) {
    object.geometry.dispose();
    const materials: Material[] = [object.material].flat();
    for (const material of materials) {
      material.dispose();
    }
  }
}

function cursorFor(layFlatMode: boolean): string {
  if (layFlatMode) {
    return 'crosshair';
  }
  return '';
}
