import 'dart:math';

import 'package:flame/components.dart';
import 'package:flame/effects.dart';
import 'package:flame/events.dart';
import 'package:flutter/material.dart';
import 'tile_model.dart';

/// Visual component for a single Mahjong tile with 3D effect.
/// Optimized for mobile screens with dynamic sizing.
class TileComponent extends PositionComponent with TapCallbacks {
  final TileModel tileModel;
  late TextComponent _textComponent;
  late RectangleComponent _topFace;
  late RectangleComponent _highlight;
  
  bool _isHinting = false;
  double _hintTimer = 0;
  bool _isRemoving = false;
  
  /// Callback function to handle tap events
  void Function(TileModel, TileComponent)? onTilePressed;

  // Dynamic sizing based on screen - set by MahjongGame
  static double tileWidth = 44.0;
  static double tileHeight = 52.0;
  static double tileDepth = 6.0;
  static double tileSpacing = 2.0;
  static double zOffsetX = 6.0;
  static double zOffsetY = 8.0;
  static double boardOffsetX = 0.0;
  static double boardOffsetY = 0.0;

  // Mahjong tile colors
  static const Color _topColor = Color(0xFFF5F5DC);
  static const Color _topSelectedColor = Color(0xFFFFE4B5);
  static const Color _leftEdgeColor = Color(0xFFD4C896);
  static const Color _bottomEdgeColor = Color(0xFFBEB48C);
  static const Color _borderColor = Color(0xFF5D4E37);
  static const Color _hintColor = Color(0xFF90EE90);

  // Tile symbols with colors
  static const List<List<dynamic>> _tileData = [
    ['1', 0xFFE53935],
    ['2', 0xFFE53935],
    ['3', 0xFFE53935],
    ['4', 0xFFE53935],
    ['5', 0xFF1E88E5],
    ['6', 0xFF1E88E5],
    ['7', 0xFF1E88E5],
    ['8', 0xFF1E88E5],
    ['N', 0xFF43A047],
    ['S', 0xFF43A047],
    ['E', 0xFF43A047],
    ['W', 0xFF43A047],
    ['A', 0xFF8E24AA],
    ['B', 0xFF8E24AA],
    ['C', 0xFFFF6F00],
    ['D', 0xFFFF6F00],
  ];

  TileComponent({required this.tileModel, this.onTilePressed})
      : super(
          size: Vector2(tileWidth + tileDepth, tileHeight + tileDepth),
          anchor: Anchor.topLeft,
          priority: tileModel.z * 1000 + tileModel.y * 10 + tileModel.x,
        );

  /// Calculate position based on current tile size settings
  void updatePosition() {
    position = Vector2(
      tileModel.x * (tileWidth + tileSpacing) + boardOffsetX - (tileModel.z * zOffsetX),
      tileModel.y * (tileHeight + tileSpacing) + boardOffsetY - (tileModel.z * zOffsetY),
    );
    size = Vector2(tileWidth + tileDepth, tileHeight + tileDepth);
  }

  @override
  Future<void> onLoad() async {
    await super.onLoad();
    
    updatePosition();

    // Bottom edge (3D effect)
    add(RectangleComponent(
      position: Vector2(tileDepth, tileHeight),
      size: Vector2(tileWidth, tileDepth),
      paint: Paint()..color = _bottomEdgeColor,
      priority: 0,
    ));

    // Left edge (3D effect)
    add(RectangleComponent(
      position: Vector2(0, tileDepth),
      size: Vector2(tileDepth, tileHeight),
      paint: Paint()..color = _leftEdgeColor,
      priority: 0,
    ));

    // Corner piece
    add(RectangleComponent(
      position: Vector2(0, tileHeight),
      size: Vector2(tileDepth, tileDepth),
      paint: Paint()..color = _bottomEdgeColor,
      priority: 0,
    ));

    // Top face (main tile surface)
    _topFace = RectangleComponent(
      position: Vector2(tileDepth, 0),
      size: Vector2(tileWidth, tileHeight),
      paint: Paint()..color = _topColor,
      priority: 1,
    );
    add(_topFace);

    // Border
    add(RectangleComponent(
      position: Vector2(tileDepth, 0),
      size: Vector2(tileWidth, tileHeight),
      paint: Paint()
        ..color = _borderColor
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1.0,
      priority: 2,
    ));

    // Highlight
    _highlight = RectangleComponent(
      position: Vector2(tileDepth + 2, 2),
      size: Vector2(tileWidth - 4, tileHeight - 4),
      paint: Paint()
        ..color = const Color.fromRGBO(255, 255, 255, 0.3)
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1,
      priority: 3,
    );
    add(_highlight);

    // Text symbol
    final symbolData = _getSymbolData(tileModel.typeId);
    final fontSize = tileWidth * 0.5;
    _textComponent = TextComponent(
      text: symbolData['symbol'] as String,
      textRenderer: TextPaint(
        style: TextStyle(
          fontSize: fontSize,
          fontWeight: FontWeight.bold,
          color: symbolData['color'] as Color,
        ),
      ),
      anchor: Anchor.center,
      position: Vector2(tileDepth + tileWidth / 2, tileHeight / 2),
      priority: 4,
    );
    add(_textComponent);
  }

  Map<String, dynamic> _getSymbolData(int typeId) {
    if (typeId < _tileData.length) {
      return {
        'symbol': _tileData[typeId][0] as String,
        'color': Color(_tileData[typeId][1] as int),
      };
    }
    return {'symbol': '?', 'color': const Color(0xFF424242)};
  }

  @override
  void update(double dt) {
    super.update(dt);
    
    if (_isHinting) {
      _hintTimer += dt;
      final pulse = (sin(_hintTimer * 6) + 1) / 2;
      _topFace.paint.color = Color.lerp(_topColor, _hintColor, pulse * 0.7)!;
      
      if (_hintTimer > 2.0) {
        _isHinting = false;
        _topFace.paint.color = _topColor;
      }
    }
  }

  @override
  void onTapUp(TapUpEvent event) {
    if (_isRemoving) return;
    event.handled = true;
    onTilePressed?.call(tileModel, this);
  }
  
  @override
  bool containsLocalPoint(Vector2 point) {
    return point.x >= tileDepth && 
           point.x <= tileDepth + tileWidth &&
           point.y >= 0 && 
           point.y <= tileHeight;
  }

  void shakeEffect() {
    if (_isRemoving) return;
    add(
      SequenceEffect([
        MoveByEffect(Vector2(-2, 0), EffectController(duration: 0.04)),
        MoveByEffect(Vector2(4, 0), EffectController(duration: 0.04)),
        MoveByEffect(Vector2(-4, 0), EffectController(duration: 0.04)),
        MoveByEffect(Vector2(2, 0), EffectController(duration: 0.04)),
      ]),
    );
  }

  /// Removes the tile with a simple animation
  void fadeOutAndRemove() {
    if (_isRemoving) return;
    _isRemoving = true;
    
    // Simple scale down and remove - avoid complex effect chains
    add(
      SequenceEffect([
        ScaleEffect.to(
          Vector2.all(0.0),
          EffectController(duration: 0.2, curve: Curves.easeIn),
        ),
        RemoveEffect(),
      ]),
    );
  }

  void setSelected(bool selected) {
    if (_isRemoving) return;
    _topFace.paint.color = selected ? _topSelectedColor : _topColor;
    _highlight.paint.color = selected
        ? const Color.fromRGBO(255, 215, 0, 0.5)
        : const Color.fromRGBO(255, 255, 255, 0.3);
  }

  void setHinted(bool hinted) {
    if (_isRemoving) return;
    if (hinted) {
      _isHinting = true;
      _hintTimer = 0;
    } else {
      _isHinting = false;
      _topFace.paint.color = _topColor;
    }
  }

  void updateTypeId(int newTypeId) {
    if (_isRemoving) return;
    tileModel.typeId = newTypeId;
    final symbolData = _getSymbolData(newTypeId);
    _textComponent.text = symbolData['symbol'] as String;
    final fontSize = tileWidth * 0.5;
    _textComponent.textRenderer = TextPaint(
      style: TextStyle(
        fontSize: fontSize,
        fontWeight: FontWeight.bold,
        color: symbolData['color'] as Color,
      ),
    );
  }
}