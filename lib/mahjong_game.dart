import 'package:flame/components.dart';
import 'package:flame/game.dart';
import 'package:flame_audio/flame_audio.dart';
import 'package:flutter/foundation.dart';
import 'game_manager.dart';
import 'tile_component.dart';
import 'tile_model.dart';

/// Main game class for Mahjong Match Two.
/// Optimized for mobile screens with responsive layout.
class MahjongGame extends FlameGame {
  final GameManager _gameManager = GameManager();
  final Map<String, TileComponent> _tileComponents = {};

  TileComponent? _selectedTile;
  bool _isProcessing = false;

  // Board dimensions for centering
  final int _boardWidth = 8;
  final int _boardHeight = 8;
  final int _maxZ = 4;

  /// Callback to notify UI of game state changes
  void Function()? onGameStateChanged;

  @override
  Future<void> onLoad() async {
    await super.onLoad();
    debugPrint('MahjongGame.onLoad()');
    camera.viewfinder.anchor = Anchor.topLeft;
    
    // Preload audio (ignore errors if assets missing)
    try {
      await FlameAudio.audioCache.loadAll(['match.mp3', 'win.mp3']);
    } catch (e) {
      debugPrint('Audio assets not found: $e');
    }
  }

  @override
  void onGameResize(Vector2 size) {
    super.onGameResize(size);
    debugPrint('onGameResize: ${size.x} x ${size.y}');
    _calculateTileSizes(size);
    
    // If we already have tiles, recreate them with new sizes
    if (_gameManager.tiles.isNotEmpty) {
      _createTileComponents();
    }
  }

  /// Calculate tile sizes based on screen dimensions
  void _calculateTileSizes(Vector2 screenSize) {
    // Reserve space for UI (top bar + bottom controls)
    final availableWidth = screenSize.x - 20;
    final availableHeight = screenSize.y - 160; // 60 top + 100 bottom

    // Calculate tile size to fit the board
    final tileWidthFromScreen = availableWidth / (_boardWidth + 1);
    final tileHeightFromScreen = availableHeight / (_boardHeight + 1);

    // Use the smaller dimension to maintain aspect ratio
    final tileSize = (tileWidthFromScreen < tileHeightFromScreen * 0.85)
        ? tileWidthFromScreen
        : tileHeightFromScreen * 0.85;

    // Set tile dimensions (clamp to reasonable values)
    TileComponent.tileWidth = tileSize.clamp(30.0, 60.0);
    TileComponent.tileHeight = (tileSize * 1.2).clamp(36.0, 72.0);
    TileComponent.tileDepth = (tileSize * 0.12).clamp(4.0, 8.0);
    TileComponent.tileSpacing = (tileSize * 0.04).clamp(1.0, 4.0);
    TileComponent.zOffsetX = (tileSize * 0.12).clamp(4.0, 10.0);
    TileComponent.zOffsetY = (tileSize * 0.16).clamp(6.0, 12.0);

    // Calculate board offset to center the pyramid
    final boardPixelWidth = _boardWidth * (TileComponent.tileWidth + TileComponent.tileSpacing);
    final boardPixelHeight = _boardHeight * (TileComponent.tileHeight + TileComponent.tileSpacing);
    
    TileComponent.boardOffsetX = (screenSize.x - boardPixelWidth) / 2 + (_maxZ * TileComponent.zOffsetX);
    TileComponent.boardOffsetY = 60 + (availableHeight - boardPixelHeight) / 2 + (_maxZ * TileComponent.zOffsetY);

    debugPrint('Tile size: ${TileComponent.tileWidth}x${TileComponent.tileHeight}');
    debugPrint('Board offset: ${TileComponent.boardOffsetX}, ${TileComponent.boardOffsetY}');
  }

  void _createTileComponents() {
    debugPrint('_createTileComponents()');
    
    _tileComponents.clear();
    final existingTiles = world.children.query<TileComponent>().toList();
    for (var c in existingTiles) {
      c.removeFromParent();
    }

    final sortedTiles = List<TileModel>.from(_gameManager.tiles)
      ..sort((a, b) {
        if (a.z != b.z) return a.z.compareTo(b.z);
        if (a.y != b.y) return a.y.compareTo(b.y);
        return a.x.compareTo(b.x);
      });

    for (var tileModel in sortedTiles) {
      final tileComponent = TileComponent(
        tileModel: tileModel,
        onTilePressed: _handleTileTap,
      );
      _tileComponents[tileModel.id] = tileComponent;
      world.add(tileComponent);
    }
    
    debugPrint('Created ${_tileComponents.length} tiles');
  }

  void _handleTileTap(TileModel tileModel, TileComponent tileComponent) {
    if (_isProcessing) return;
    
    debugPrint('Tap: ${tileModel.id} (type=${tileModel.typeId})');
    
    if (_gameManager.isTileLocked(tileModel)) {
      debugPrint('Tile locked');
      tileComponent.shakeEffect();
      return;
    }

    if (_selectedTile == null) {
      _selectedTile = tileComponent;
      tileComponent.setSelected(true);
    } else if (_selectedTile == tileComponent) {
      _selectedTile!.setSelected(false);
      _selectedTile = null;
    } else {
      final firstTileModel = _selectedTile!.tileModel;

      if (firstTileModel.typeId == tileModel.typeId) {
        debugPrint('MATCH!');
        _isProcessing = true;
        
        _selectedTile!.fadeOutAndRemove();
        tileComponent.fadeOutAndRemove();
        
        _gameManager.removeMatchedPair(firstTileModel, tileModel);
        _tileComponents.remove(firstTileModel.id);
        _tileComponents.remove(tileModel.id);
        
        // Auto-save game state
        _gameManager.saveGame();

        _selectedTile = null;
        
        // Check for win condition
        final isWin = !_gameManager.hasRemainingTiles;
        
        // Play appropriate sound
        try {
          if (isWin) {
            // Prioritize win sound
            FlameAudio.play('win.mp3');
          } else {
            FlameAudio.play('match.mp3');
          }
        } catch (e) {
          // Ignore
        }
        
        // Reset processing flag after animation
        Future.delayed(const Duration(milliseconds: 250), () {
          _isProcessing = false;
        });
        
        // Notify UI immediately so win screen appears
        onGameStateChanged?.call();
      } else {
        _selectedTile!.setSelected(false);
        _selectedTile = tileComponent;
        tileComponent.setSelected(true);
      }
    }
  }

  // ============ Public API ============

  void newGame() {
    debugPrint('newGame()');
    _isProcessing = false;
    _selectedTile = null;
    _gameManager.initializeGame();
    _createTileComponents();
    onGameStateChanged?.call();
  }

  void shuffle() {
    if (_isProcessing) return;
    debugPrint('shuffle()');
    _gameManager.shuffle();

    for (var tileModel in _gameManager.tiles) {
      _tileComponents[tileModel.id]?.updateTypeId(tileModel.typeId);
    }
  }

  void undo() {
    if (_isProcessing) return;
    debugPrint('undo()');
    _gameManager.undo();
    _createTileComponents();
    _selectedTile = null;
    onGameStateChanged?.call();
  }

  void showHint() {
    if (_isProcessing) return;
    debugPrint('showHint()');
    final hint = _gameManager.getHint();
    if (hint != null && hint.length == 2) {
      _tileComponents[hint[0].id]?.setHinted(true);
      _tileComponents[hint[1].id]?.setHinted(true);
      debugPrint('Hint: ${hint[0].id} and ${hint[1].id}');
    } else {
      debugPrint('No hint available');
    }
  }

  Future<void> saveGame() async {
    debugPrint('saveGame()');
    await _gameManager.saveGame();
  }

  Future<void> loadGame() async {
    debugPrint('loadGame()');
    final loaded = await _gameManager.loadGame();
    if (loaded) {
      _createTileComponents();
      _selectedTile = null;
      onGameStateChanged?.call();
    }
  }

  bool get hasRemainingTiles => _gameManager.hasRemainingTiles;
  bool get canUndo => _gameManager.canUndo;
  int get remainingTileCount => _gameManager.tiles.length;
}