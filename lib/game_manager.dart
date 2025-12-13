import 'dart:convert';
import 'dart:math';
import 'package:shared_preferences/shared_preferences.dart';
import 'tile_model.dart';

/// Manages the game state, tile logic, and persistence for Mahjong Match Two.
class GameManager {
  final List<TileModel> _tiles = [];
  final List<List<TileModel>> _matchHistory = [];
  final Random _random = Random();

  /// Number of different tile types available
  static const int tileTypeCount = 16;

  /// Returns an unmodifiable view of current tiles
  List<TileModel> get tiles => List.unmodifiable(_tiles);

  /// Returns whether any tiles remain on the board
  bool get hasRemainingTiles => _tiles.isNotEmpty;

  /// Returns whether undo is available
  bool get canUndo => _matchHistory.isNotEmpty;

  /// Initializes a new game with a classic Mahjong Solitaire pyramid layout.
  /// Creates a visually interesting stacked layout similar to traditional games.
  void initializeGame() {
    _tiles.clear();
    _matchHistory.clear();

    int tileId = 0;

    // Create a classic turtle/pyramid layout
    // Layer 0 (bottom): Large base with some gaps
    final layer0Pattern = [
      //  0  1  2  3  4  5  6  7
      [0, 0, 1, 1, 1, 1, 0, 0], // row 0
      [0, 1, 1, 1, 1, 1, 1, 0], // row 1
      [1, 1, 1, 1, 1, 1, 1, 1], // row 2
      [1, 1, 1, 1, 1, 1, 1, 1], // row 3
      [1, 1, 1, 1, 1, 1, 1, 1], // row 4
      [1, 1, 1, 1, 1, 1, 1, 1], // row 5
      [0, 1, 1, 1, 1, 1, 1, 0], // row 6
      [0, 0, 1, 1, 1, 1, 0, 0], // row 7
    ];

    // Layer 1: Smaller layer
    final layer1Pattern = [
      //  0  1  2  3  4  5
      [0, 1, 1, 1, 1, 0], // row 0
      [1, 1, 1, 1, 1, 1], // row 1
      [1, 1, 1, 1, 1, 1], // row 2
      [1, 1, 1, 1, 1, 1], // row 3
      [1, 1, 1, 1, 1, 1], // row 4
      [0, 1, 1, 1, 1, 0], // row 5
    ];

    // Layer 2: Even smaller
    final layer2Pattern = [
      //  0  1  2  3
      [0, 1, 1, 0], // row 0
      [1, 1, 1, 1], // row 1
      [1, 1, 1, 1], // row 2
      [0, 1, 1, 0], // row 3
    ];

    // Layer 3: Small top
    final layer3Pattern = [
      //  0  1
      [1, 1], // row 0
      [1, 1], // row 1
    ];

    // Generate tiles for each layer
    for (int y = 0; y < layer0Pattern.length; y++) {
      for (int x = 0; x < layer0Pattern[y].length; x++) {
        if (layer0Pattern[y][x] == 1) {
          _tiles.add(TileModel(
            id: 'tile_${tileId++}',
            x: x,
            y: y,
            z: 0,
            typeId: 0,
          ));
        }
      }
    }

    for (int y = 0; y < layer1Pattern.length; y++) {
      for (int x = 0; x < layer1Pattern[y].length; x++) {
        if (layer1Pattern[y][x] == 1) {
          _tiles.add(TileModel(
            id: 'tile_${tileId++}',
            x: x + 1, // Offset to center
            y: y + 1,
            z: 1,
            typeId: 0,
          ));
        }
      }
    }

    for (int y = 0; y < layer2Pattern.length; y++) {
      for (int x = 0; x < layer2Pattern[y].length; x++) {
        if (layer2Pattern[y][x] == 1) {
          _tiles.add(TileModel(
            id: 'tile_${tileId++}',
            x: x + 2, // Offset to center
            y: y + 2,
            z: 2,
            typeId: 0,
          ));
        }
      }
    }

    for (int y = 0; y < layer3Pattern.length; y++) {
      for (int x = 0; x < layer3Pattern[y].length; x++) {
        if (layer3Pattern[y][x] == 1) {
          _tiles.add(TileModel(
            id: 'tile_${tileId++}',
            x: x + 3, // Offset to center
            y: y + 3,
            z: 3,
            typeId: 0,
          ));
        }
      }
    }

    // Generate typeIds in pairs for solvability
    _assignTypeIds();
  }

  /// Assigns type IDs in pairs to ensure the puzzle is solvable
  void _assignTypeIds() {
    final List<int> typeIds = [];

    // Generate typeIds in pairs
    for (int i = 0; i < _tiles.length ~/ 2; i++) {
      final typeId = _random.nextInt(tileTypeCount);
      typeIds.add(typeId);
      typeIds.add(typeId);
    }

    // Shuffle the typeIds
    typeIds.shuffle(_random);

    // Assign typeIds to tiles
    for (int i = 0; i < _tiles.length; i++) {
      _tiles[i].typeId = typeIds[i];
    }
  }

  /// Checks if a tile is locked (cannot be selected).
  /// A tile is locked if:
  /// - Rule A: Another tile exists at z+1 that is directly on top (same x,y position)
  /// - Rule B: Tiles exist on BOTH left AND right sides (same z, same y, adjacent x)
  /// 
  /// A tile is FREE (selectable) if:
  /// - Nothing is directly on top of it AND
  /// - It has at least one free side (left OR right is empty)
  bool isTileLocked(TileModel tile) {
    // Rule A: Check if any tile exists directly on top at z+1
    // In Mahjong Solitaire, a tile on layer z+1 blocks the tile if it's at the SAME x,y
    for (var otherTile in _tiles) {
      if (otherTile.z == tile.z + 1 && 
          otherTile.x == tile.x && 
          otherTile.y == tile.y) {
        return true; // Blocked by tile directly on top
      }
    }

    // Rule B: Check if tile is sandwiched between left AND right neighbors
    // A tile is free if it has at least one open side
    bool hasLeftNeighbor = false;
    bool hasRightNeighbor = false;

    for (var otherTile in _tiles) {
      if (otherTile.z == tile.z && otherTile.y == tile.y) {
        if (otherTile.x == tile.x - 1) {
          hasLeftNeighbor = true;
        }
        if (otherTile.x == tile.x + 1) {
          hasRightNeighbor = true;
        }
      }
    }

    // Tile is locked only if it has neighbors on BOTH sides
    return hasLeftNeighbor && hasRightNeighbor;
  }

  /// Shuffles the typeIds of all tiles without changing positions.
  /// Ensures pairs exist for solvability.
  void shuffle() {
    _assignTypeIds();
  }

  /// Undoes the last match, restoring the pair to the board.
  void undo() {
    if (_matchHistory.isNotEmpty) {
      final lastMatch = _matchHistory.removeLast();
      for (var tile in lastMatch) {
        _tiles.add(tile);
      }
    }
  }

  /// Returns a hint (pair of matchable, unlocked tiles) or null if none available.
  List<TileModel>? getHint() {
    final availableTiles = _tiles.where((tile) => !isTileLocked(tile)).toList();

    for (int i = 0; i < availableTiles.length; i++) {
      for (int j = i + 1; j < availableTiles.length; j++) {
        if (availableTiles[i].typeId == availableTiles[j].typeId) {
          return [availableTiles[i], availableTiles[j]];
        }
      }
    }

    return null;
  }

  /// Removes a matched pair from the board and stores in history for undo.
  void removeMatchedPair(TileModel tile1, TileModel tile2) {
    _matchHistory.add([tile1, tile2]);
    _tiles.remove(tile1);
    _tiles.remove(tile2);
  }

  /// Saves the current game state to SharedPreferences.
  Future<void> saveGame() async {
    final prefs = await SharedPreferences.getInstance();
    final gameState = {
      'tiles': _tiles.map((tile) => tile.toJson()).toList(),
      'matchHistory': _matchHistory
          .map((pair) => pair.map((tile) => tile.toJson()).toList())
          .toList(),
    };
    await prefs.setString('mahjong_game_state', jsonEncode(gameState));
  }

  /// Loads the game state from SharedPreferences.
  Future<bool> loadGame() async {
    final prefs = await SharedPreferences.getInstance();
    final gameStateString = prefs.getString('mahjong_game_state');

    if (gameStateString != null) {
      try {
        final gameState = jsonDecode(gameStateString);

        _tiles.clear();
        for (var tileJson in gameState['tiles']) {
          _tiles.add(TileModel.fromJson(tileJson));
        }

        _matchHistory.clear();
        for (var pairJson in gameState['matchHistory']) {
          _matchHistory.add(
            (pairJson as List)
                .map<TileModel>((tileJson) => TileModel.fromJson(tileJson))
                .toList(),
          );
        }
        return true;
      } catch (e) {
        return false;
      }
    }
    return false;
  }
}