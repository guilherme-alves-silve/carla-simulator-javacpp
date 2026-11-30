# Notebooks

Java notebooks that drive CARLA through the binding of this repository,
inside Jupyter. They are the executable documentation of the API: every
notebook is a short script that talks to a real CARLA server and prints
what it got back.

| Notebook | What it does |
| --- | --- |
| [01_discovery](01_discovery.ipynb) | The library on the classpath, the server reached, the methods the binding adds on top of the upstream C++ client. |
| [02_route](02_route.ipynb) | The topology of the map in one round trip and the A\* route planner over it. |
| [03_pedestrians](03_pedestrians.ipynb) | Walking a pedestrian by hand and letting the AI controller walk it. |
| [04_location_anomaly_and_rl](04_location_anomaly_and_rl.ipynb) | Why `getLocation()` reads `(0,0,0)` right after a spawn, and a pure RL loop written by hand. |
| [05_rl_environment](05_rl_environment.ipynb) | The `CarlaEnv` of the **java-rl-dqn-to-rainbow** project running inside the notebook, with DJL and the embedded CPython. |

The first three only need this repository. The last two need the
**java-rl-dqn-to-rainbow** project on the classpath as well: the action
space, the reward function and the environment come from it.

## Requirements

- a CARLA server on `localhost:2000` (the version the project targets is
  0.9.16);
- the JARs of this repository, built with `scripts/build-javacpp.ps1`
  (Windows) or `scripts/build-javacpp.sh` (Linux);
- the Java kernel of Jupyter, installed by the script below.

## Install the kernel

The notebooks are Java notebooks: they need the
[IJava](https://github.com/SpencerPark/IJava) kernel and a classpath with
the binding, its native library and the JavaCPP runtime. The script puts
all of it in place, reading the versions from the POM:

```powershell
powershell -ExecutionPolicy Bypass -File notebooks/install-kernel.ps1
```

```bash
bash notebooks/install-kernel.sh
```

It installs the kernel as `java-carla` (the name the notebooks ask for)
in the kernel directory of Jupyter, and copies the libraries next to it.

## Run them

```bash
jupyter lab --notebook-dir=notebooks
```

The kernel shows up as *Java (CARLA)*.

Without a browser, the cells of a notebook run against the kernel and
print their output:

```bash
python notebooks/run_nb.py notebooks/03_pedestrians.src
```

## The source of a notebook

Each notebook has a `.src` file next to it: the editable source, with the
cells separated by a line of three percent signs and a `#MD` marker for
the markdown ones. `make_nb.py` builds the `.ipynb` from it:

```bash
python notebooks/make_nb.py 03_pedestrians notebooks/03_pedestrians.src
```

The generator writes the notebook without outputs. To refresh the outputs
of a notebook, execute it with `nbconvert`:

```bash
jupyter nbconvert --to notebook --execute --inplace \
    --ExecutePreprocessor.kernel_name=java-carla notebooks/03_pedestrians.ipynb
```

## Note on the API version

The notebooks use the API of the current release (0.4.0). Two details of
the server are easy to trip over, and the notebooks show them on
purpose:

- the state of an actor is read from the last frame the client received,
  so `getLocation()` reads `(0,0,0)` right after a spawn (notebook 04);
- the walker AI controller has to be created with the walker it drives as
  its parent, and its speed and target only work after `start()` (notebook
  03).
